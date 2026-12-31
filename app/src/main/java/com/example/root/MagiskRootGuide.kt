package com.example.root

import com.example.device.DeviceProfile
import com.example.device.OemProfile

data class RootGuideStep(
    val id: String,
    val stepNumber: Int,
    val title: String,
    val summary: String,
    val warningNote: String? = null,
    val commands: List<Pair<String, String>> = emptyList(),
    val autoDetectedDone: Boolean = false
)

data class RootGuidePlan(
    val deviceLabel: String,
    val partitionTarget: String,
    val flashMethodLabel: String,
    val slotNote: String,
    val oemWarning: String?,
    val officialMagiskUrl: String,
    val steps: List<RootGuideStep>
)

/**
 * Generates an accurate, device-specific, actionable sequence of steps to
 * achieve and finalize full Magisk root (supporting `init_boot.img` on Android 13+,
 * A/B slots, Samsung Odin/AP tar workflows, and post-root Zygisk/DenyList hardening).
 */
object MagiskRootGuide {

    const val OFFICIAL_MAGISK_RELEASES_URL = "https://github.com/topjohnwu/Magisk/releases/latest"

    fun buildPlan(profile: DeviceProfile?, status: MagiskStatus): RootGuidePlan {
        val isSamsung = profile?.oemProfile == OemProfile.SAMSUNG_ONE_UI
        val partition = status.targetBootPartition // "init_boot" or "boot"
        val imageFile = "$partition.img"
        val deviceLabel = profile?.displayName ?: "Android Device"
        val slotNote = status.slotSummary
        val flashMethod = if (isSamsung) "Odin (Download Mode) • AP_*.tar" else "fastboot ($partition)"
        val oemWarning = when {
            isSamsung ->
                "Samsung note: Unlocking the bootloader permanently trips Knox (eFuse 0x1), disables Samsung Wallet/Pass/Secure Folder, and wipes all data."
            profile?.oemProfile == OemProfile.XIAOMI_HYPER_OS ->
                "Xiaomi note: Bootloader unlock typically requires binding a Mi Account in Developer Options and waiting for unlock approval."
            profile?.oemProfile == OemProfile.ONEPLUS_OXYGEN ->
                "OnePlus note: Ensure exact OxygenOS firmware build matches your installed build number before patching $imageFile."
            else ->
                "Warning: Unlocking the bootloader performs a factory reset and wipes all user data. Back up everything first."
        }

        val slotFlag = if (status.isAbDevice) {
            "fastboot flash $partition magisk_patched.img  # or ${partition}${status.abSlotSuffix}"
        } else {
            "fastboot flash $partition magisk_patched.img"
        }

        val steps = if (isSamsung) {
            listOf(
                RootGuideStep(
                    id = "backup_data",
                    stepNumber = 1,
                    title = "Back up all data & check build number",
                    summary = "Note your exact Model (${profile?.model ?: "SM-..."}) and Build/CSC so you download the matching Samsung firmware.",
                    warningNote = "Unlocking the bootloader factory-resets the device and trips Knox permanently.",
                    commands = listOf(
                        "Inspect build & model" to "adb shell getprop ro.product.model; adb shell getprop ro.build.display.id"
                    ),
                    autoDetectedDone = status.isBootloaderUnlocked == true || status.isRootGranted
                ),
                RootGuideStep(
                    id = "dev_opts_oem",
                    stepNumber = 2,
                    title = "Enable Developer Options, USB Debugging & OEM Unlocking",
                    summary = "Settings → About tablet/phone → Software information → tap Build number 7 times. Then enable OEM Unlocking and USB Debugging.",
                    autoDetectedDone = status.isUsbDebuggingEnabled || status.oemUnlockAllowed == true || status.isRootGranted
                ),
                RootGuideStep(
                    id = "unlock_bootloader",
                    stepNumber = 3,
                    title = "Unlock bootloader via Download Mode",
                    summary = "Power off → hold Vol Up + Vol Down while connecting USB → long-press Vol Up to enter Device Unlock Mode → confirm Unlock Bootloader. Device will wipe and reboot.",
                    warningNote = "After reboot, complete initial setup, connect to Wi-Fi once, and confirm OEM Unlocking shows greyed-out 'Bootloader already unlocked'.",
                    autoDetectedDone = status.isBootloaderUnlocked == true || status.isRootGranted
                ),
                RootGuideStep(
                    id = "install_magisk_apk",
                    stepNumber = 4,
                    title = "Install latest official Magisk APK",
                    summary = "Download the APK only from topjohnwu's official GitHub releases and install it on this device.",
                    commands = listOf(
                        "Official release URL" to OFFICIAL_MAGISK_RELEASES_URL
                    ),
                    autoDetectedDone = status.isMagiskInstalled || status.isRootGranted
                ),
                RootGuideStep(
                    id = "patch_ap_tar",
                    stepNumber = 5,
                    title = "Patch the AP_*.tar firmware file in Magisk",
                    summary = "Copy the matching AP_*.tar.md5 file to /sdcard/Download/. Open Magisk → Install → Select and Patch a File → pick AP_*.tar → wait for magisk_patched_[random].tar.",
                    warningNote = "Copy the patched magisk_patched_*.tar back to your PC via ADB or USB.",
                    commands = listOf(
                        "Pull patched tar to PC" to "adb pull /sdcard/Download/ ."
                    ),
                    autoDetectedDone = status.isRootGranted
                ),
                RootGuideStep(
                    id = "flash_odin",
                    stepNumber = 6,
                    title = "Flash patched tar with Odin (BL + AP + CP + CSC)",
                    summary = "Reboot to Download Mode. In Odin load patched magisk_patched.tar into AP, plus stock BL, CP, and CSC (use CSC, NOT HOME_CSC, for initial root wipe). Start flash.",
                    commands = listOf(
                        "Reboot to Download Mode" to "adb reboot download"
                    ),
                    autoDetectedDone = status.isRootGranted
                ),
                RootGuideStep(
                    id = "verify_grant_root",
                    stepNumber = 7,
                    title = "Open Magisk, finish setup & grant root here",
                    summary = "Launch Magisk once after boot to complete additional setup (auto-reboots), then tap 'Authorize Magisk Root' in Android-Root--Runixlabs.",
                    commands = listOf(
                        "Verify UID 0 in ADB" to "adb shell su -c 'id; magisk -v'"
                    ),
                    autoDetectedDone = status.isRootGranted
                ),
                RootGuideStep(
                    id = "harden_post_root",
                    stepNumber = 8,
                    title = "Finalize: Zygisk, DenyList & Boot Hooks",
                    summary = "Enable Zygisk and Enforce DenyList below, add banking/integrity apps to DenyList, and install the service.d boot hook (and optional Sui module for silent Shizuku).",
                    commands = listOf(
                        "Enable DenyList via CLI" to "su -c 'magisk --denylist enable'"
                    ),
                    autoDetectedDone = status.isRootGranted && (status.isZygiskEnabled || status.isDenyListEnforced) && status.isBootHookInstalled
                )
            )
        } else {
            listOf(
                RootGuideStep(
                    id = "backup_data",
                    stepNumber = 1,
                    title = "Back up data & verify exact firmware build",
                    summary = "Download the factory firmware matching your exact installed build ID so $imageFile matches your kernel & AVB state.",
                    warningNote = oemWarning,
                    commands = listOf(
                        "Check build & slot" to "adb shell getprop ro.build.display.id; adb shell getprop ro.boot.slot_suffix"
                    ),
                    autoDetectedDone = status.isBootloaderUnlocked == true || status.isRootGranted
                ),
                RootGuideStep(
                    id = "dev_opts_oem",
                    stepNumber = 2,
                    title = "Enable Developer Options, USB Debugging & OEM Unlocking",
                    summary = "Settings → About phone → tap Build number 7 times → Developer options → enable OEM Unlocking and USB Debugging.",
                    autoDetectedDone = status.isUsbDebuggingEnabled || status.oemUnlockAllowed == true || status.isRootGranted
                ),
                RootGuideStep(
                    id = "unlock_bootloader",
                    stepNumber = 3,
                    title = "Unlock bootloader via fastboot",
                    summary = "Connect to your PC with Platform Tools installed, reboot to bootloader, verify fastboot sees the device, and unlock.",
                    warningNote = "This wipes all user data and restarts the device.",
                    commands = listOf(
                        "Reboot to bootloader" to "adb reboot bootloader",
                        "Check connection" to "fastboot devices",
                        "Unlock (modern devices)" to "fastboot flashing unlock",
                        "Unlock (older devices)" to "fastboot oem unlock"
                    ),
                    autoDetectedDone = status.isBootloaderUnlocked == true || status.isRootGranted
                ),
                RootGuideStep(
                    id = "install_magisk_apk",
                    stepNumber = 4,
                    title = "Install latest official Magisk APK",
                    summary = "Install the official Magisk APK from topjohnwu/Magisk releases and verify the Ramdisk / Partition line on Magisk's home screen.",
                    commands = listOf(
                        "Official release URL" to OFFICIAL_MAGISK_RELEASES_URL
                    ),
                    autoDetectedDone = status.isMagiskInstalled || status.isRootGranted
                ),
                RootGuideStep(
                    id = "extract_patch_img",
                    stepNumber = 5,
                    title = "Extract & patch $imageFile in Magisk",
                    summary = "This device targets '$partition' ($slotNote). Extract $imageFile from your firmware, push it to Download/, then in Magisk tap Install → Select and Patch a File.",
                    commands = listOf(
                        "Push $imageFile" to "adb push $imageFile /sdcard/Download/",
                        "Pull patched image" to "adb pull /sdcard/Download/ ."
                    ),
                    autoDetectedDone = status.isRootGranted
                ),
                RootGuideStep(
                    id = "flash_fastboot",
                    stepNumber = 6,
                    title = "Flash patched image to $partition via fastboot",
                    summary = "Boot into bootloader/fastboot mode and flash your magisk_patched_*.img to the $partition partition, then reboot.",
                    warningNote = if (partition == "init_boot") {
                        "Detected Android 13+/init_boot architecture — do NOT flash init_boot patched image to boot!"
                    } else {
                        "Always flash only to the matching partition ($partition) for your exact firmware build."
                    },
                    commands = listOf(
                        "Reboot to bootloader" to "adb reboot bootloader",
                        "Flash $partition" to slotFlag,
                        "Reboot system" to "fastboot reboot"
                    ),
                    autoDetectedDone = status.isRootGranted
                ),
                RootGuideStep(
                    id = "verify_grant_root",
                    stepNumber = 7,
                    title = "Complete Magisk setup & authorize root",
                    summary = "Open Magisk after boot to finalize environment setup, then tap 'Authorize Magisk Root' in Android-Root--Runixlabs.",
                    commands = listOf(
                        "Verify UID 0 & version" to "adb shell su -c 'id; magisk -v; getenforce'"
                    ),
                    autoDetectedDone = status.isRootGranted
                ),
                RootGuideStep(
                    id = "harden_post_root",
                    stepNumber = 8,
                    title = "Finalize: Zygisk, DenyList & Boot Hooks",
                    summary = "Enable Zygisk + Enforce DenyList, add sensitive apps to DenyList, and install Android-Root--Runixlabs's service.d boot hook (plus optional post-fs-data.d props hook).",
                    commands = listOf(
                        "Enable DenyList via CLI" to "su -c 'magisk --denylist enable'"
                    ),
                    autoDetectedDone = status.isRootGranted && (status.isZygiskEnabled || status.isDenyListEnforced) && status.isBootHookInstalled
                )
            )
        }

        return RootGuidePlan(
            deviceLabel = deviceLabel,
            partitionTarget = partition,
            flashMethodLabel = flashMethod,
            slotNote = slotNote,
            oemWarning = oemWarning,
            officialMagiskUrl = OFFICIAL_MAGISK_RELEASES_URL,
            steps = steps
        )
    }

    fun buildPostFsDataHookTemplate(): String = """
        #!/system/bin/sh
        # Android-Root--Runixlabs Magisk post-fs-data.d hook
        # Runs early in boot BEFORE Zygote starts.
        # Keep edits minimal and non-blocking to avoid bootloops.
        LOG=/data/local/tmp/shizuku_edge_pfd.log
        echo "$(date) [post-fs-data] Magisk $(magisk -v 2>/dev/null) active" >> "${'$'}LOG"
        # Example safe resetprop (uncomment only if needed):
        # resetprop -n ro.debuggable 0
    """.trimIndent()

    fun buildSepolicyTemplate(): String = """
        # Magisk sepolicy.rule template (place in /data/adb/modules/<id>/sepolicy.rule)
        # Always test live rules cautiously; bad policies can cause bootloops.
        # Example: allow shell to read a custom Unix socket directory
        allow untrusted_app_all shell_data_file dir search
        allow shell system_file file { read open getattr }
    """.trimIndent()
}
