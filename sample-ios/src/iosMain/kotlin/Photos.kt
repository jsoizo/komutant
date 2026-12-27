package sample

import platform.Foundation.NSURL

fun isPhoto(path: String): Boolean = NSURL.fileURLWithPath(path).pathExtension == "heic"

fun isLargePhoto(megabytes: Int): Boolean = megabytes > 10
