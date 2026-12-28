package com.goosessh.app

/** Routes hardware volume keys to the active terminal screen when it wants them. */
object VolumeKeyRouter {
    var onVolumeKey: ((Int) -> Boolean)? = null
}
