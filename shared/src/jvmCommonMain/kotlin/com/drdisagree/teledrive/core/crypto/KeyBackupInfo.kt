package com.drdisagree.teledrive.core.crypto

/** [driveKey]: cópia TDKB v2 de uma chave própria de disco (TeleDrive 1.8, «#drivekey»). */
data class KeyBackupInfo(val hint: String?, val driveKey: Boolean = false)
