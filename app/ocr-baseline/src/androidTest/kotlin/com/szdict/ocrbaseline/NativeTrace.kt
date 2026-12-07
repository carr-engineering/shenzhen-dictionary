package com.szdict.ocrbaseline

/** Optional diagnostic hook, used only when the instrumentation argument enables it. */
internal object NativeTrace {
    init { System.loadLibrary("ocrtrace") }
    external fun install(directory: String, mode: Int): String
    external fun setTag(value: String)
    external fun uninstall()
}
