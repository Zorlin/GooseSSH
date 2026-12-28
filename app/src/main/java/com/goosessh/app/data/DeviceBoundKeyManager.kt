package com.goosessh.app.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.connectbot.sshlib.AuthPublicKey
import org.connectbot.sshlib.SshSigning
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.UUID

data class SshPublicKeyInfo(
    val algorithmName: String,
    val blob: ByteArray,
)

data class GeneratedDeviceBoundKey(
    val alias: String,
    val publicKeyLine: String,
)

/**
 * Generates and signs with non-exportable Android Keystore keys. The private key
 * never leaves the Keystore/TEE/StrongBox; SSH authentication is completed through
 * sshlib's [org.connectbot.sshlib.AuthHandler] callback flow.
 */
class DeviceBoundKeyManager(context: Context) {
    private val appContext = context.applicationContext

    fun generate(algorithm: KeyAlgorithm): Result<GeneratedDeviceBoundKey> = runCatching {
        require(algorithm != KeyAlgorithm.ED25519) {
            "Device-bound keys support ECDSA P-256 and RSA; choose a different protection for Ed25519"
        }
        val alias = "goosessh.device.${UUID.randomUUID()}"
        // Some StrongBox implementations reject RSA PKCS#1 SHA-512 signing, which
        // SSH servers prefer (rsa-sha2-512). Use StrongBox for ECDSA and the
        // TEE-backed Keystore key for RSA to keep rsa-sha2-512 working.
        val strongBoxAvailable = algorithm == KeyAlgorithm.ECDSA_P256 &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        val keyPair: KeyPair = if (strongBoxAvailable) {
            runCatching { generateKeyPair(alias, algorithm, strongBox = true) }
                .getOrElse {
                    runCatching { delete(alias) }
                    generateKeyPair(alias, algorithm, strongBox = false)
                }
        } else {
            generateKeyPair(alias, algorithm, strongBox = false)
        }
        val info = encodeSshPublicKey(keyPair.public)
        val line = "${info.algorithmName} ${Base64.encodeToString(info.blob, Base64.NO_WRAP)} goosessh-device"
        GeneratedDeviceBoundKey(alias, line)
    }

    fun authPublicKey(alias: String): AuthPublicKey {
        val publicKey = keyStore().getCertificate(alias)?.publicKey
            ?: error("Device-bound key is unavailable on this device")
        val info = encodeSshPublicKey(publicKey)
        return AuthPublicKey(info.algorithmName, info.blob)
    }

    fun sign(alias: String, sshAlgorithmName: String, data: ByteArray): ByteArray {
        val privateKey = keyStore().getKey(alias, null) as? PrivateKey
            ?: error("Device-bound key is unavailable on this device")
        val jcaAlgorithm = when {
            sshAlgorithmName.startsWith("ecdsa-sha2-nistp256") -> "SHA256withECDSA"
            sshAlgorithmName == "rsa-sha2-512" -> "SHA512withRSA"
            sshAlgorithmName == "rsa-sha2-256" -> "SHA256withRSA"
            sshAlgorithmName == "ssh-rsa" -> "SHA1withRSA"
            else -> error("Unsupported device-bound signature algorithm: $sshAlgorithmName")
        }
        return encodeSshSignature(sshAlgorithmName, signRaw(privateKey, jcaAlgorithm, data))
    }

    fun hasKey(alias: String): Boolean =
        runCatching { keyStore().containsAlias(alias) }.getOrDefault(false)

    fun delete(alias: String) {
        runCatching { keyStore().deleteEntry(alias) }
    }

    private fun signRaw(privateKey: PrivateKey, jcaAlgorithm: String, data: ByteArray): ByteArray {
        val signer = Signature.getInstance(jcaAlgorithm)
        signer.initSign(privateKey)
        signer.update(data)
        return signer.sign()
    }

    private fun generateKeyPair(alias: String, algorithm: KeyAlgorithm, strongBox: Boolean): KeyPair {
        val builder = when (algorithm) {
            KeyAlgorithm.ECDSA_P256 -> {
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setUserAuthenticationRequired(false)
            }
            KeyAlgorithm.RSA_2048, KeyAlgorithm.RSA_4096 -> {
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .setKeySize(if (algorithm == KeyAlgorithm.RSA_4096) 4096 else 2048)
                    .setUserAuthenticationRequired(false)
            }
            KeyAlgorithm.ED25519 -> error("Ed25519 is not supported for device-bound keys")
        }
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        val generator = KeyPairGenerator.getInstance(
            when (algorithm) {
                KeyAlgorithm.ECDSA_P256 -> KeyProperties.KEY_ALGORITHM_EC
                else -> KeyProperties.KEY_ALGORITHM_RSA
            },
            KEYSTORE,
        )
        generator.initialize(builder.build())
        return generator.generateKeyPair()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val ECDSA_P256 = "ecdsa-sha2-nistp256"
        private const val CURVE_P256 = "nistp256"

        internal fun encodeSshPublicKey(publicKey: PublicKey): SshPublicKeyInfo = when (publicKey) {
            is ECPublicKey -> {
                val fieldSize = (publicKey.params.order.bitLength() + 7) / 8
                require(fieldSize == 32) { "Only P-256 device-bound EC keys are supported" }
                val x = fixedWidth(publicKey.w.affineX, fieldSize)
                val y = fixedWidth(publicKey.w.affineY, fieldSize)
                val point = byteArrayOf(0x04) + x + y
                SshPublicKeyInfo(
                    algorithmName = ECDSA_P256,
                    blob = sshString(ECDSA_P256.toByteArray(Charsets.US_ASCII)) +
                        sshString(CURVE_P256.toByteArray(Charsets.US_ASCII)) +
                        sshString(point),
                )
            }
            is RSAPublicKey -> SshPublicKeyInfo(
                algorithmName = "ssh-rsa",
                blob = sshString("ssh-rsa".toByteArray(Charsets.US_ASCII)) +
                    sshString(publicKey.publicExponent.toByteArray()) +
                    sshString(publicKey.modulus.toByteArray()),
            )
            else -> error("Unsupported device-bound key type: ${publicKey.algorithm}")
        }

        internal fun encodeSshSignature(sshAlgorithmName: String, rawSignature: ByteArray): ByteArray {
            if (sshAlgorithmName.startsWith("ecdsa-sha2-")) {
                return SshSigning.encodeEcdsaSignature(sshAlgorithmName, rawSignature)
            }
            return sshString(sshAlgorithmName.toByteArray(Charsets.US_ASCII)) + sshString(rawSignature)
        }

        internal fun sshString(value: ByteArray): ByteArray {
            val output = ByteArrayOutputStream()
            DataOutputStream(output).use { stream ->
                stream.writeInt(value.size)
                stream.write(value)
            }
            return output.toByteArray()
        }

        private fun fixedWidth(value: BigInteger, size: Int): ByteArray {
            val bytes = value.toByteArray()
            val unsigned = if (bytes.size > size && bytes[0] == 0.toByte()) {
                bytes.copyOfRange(1, bytes.size)
            } else {
                bytes
            }
            require(unsigned.size <= size) { "Integer does not fit in $size bytes" }
            val result = ByteArray(size)
            System.arraycopy(unsigned, 0, result, size - unsigned.size, unsigned.size)
            return result
        }
    }
}
