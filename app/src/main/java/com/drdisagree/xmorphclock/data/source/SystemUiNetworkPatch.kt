package com.drdisagree.xmorphclock.data.source

object SystemUiNetworkPatch {

    suspend fun apply(): Boolean = RootShell.run(SCRIPT)

    private const val RULE = "typeattribute systemui_app netdomain"
    private const val SCRIPT = "if command -v magiskpolicy >/dev/null 2>&1; then magiskpolicy --live \"$RULE\"; " +
        "elif [ -x /data/adb/ksud ]; then /data/adb/ksud sepolicy patch \"$RULE\"; " +
        "elif command -v ksud >/dev/null 2>&1; then ksud sepolicy patch \"$RULE\"; " +
        "else exit 127; fi"
}
