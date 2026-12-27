package sample

import android.os.Build

fun needsChannel(sdk: Int): Boolean = sdk >= Build.VERSION_CODES.O

fun needsPermission(sdk: Int): Boolean = sdk >= Build.VERSION_CODES.TIRAMISU
