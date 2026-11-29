package app.revanced.rvxa6.patches.youtube.utils.settings

import app.revanced.patcher.extensions.replaceInstruction
import app.revanced.patcher.patch.BytecodePatchContext
import app.revanced.patcher.patch.booleanOption
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.util.logging.Logger

/*
 * Bytecode half of the launch guard (ported from the Nai64Patches "Bypass ..." patches, which matched real call
 * sites in YouTube: 4 instant-app, 1 keyguard-secure, 1 overlay, 1 package-suspended checks).
 *
 * Each rule folds `invoke-* {..}, <Framework;->method()Z` + `move-result vX` into `const/16 vX, <0|1>` + `nop`.
 * Differences from the Nai64 helper: `const/16` instead of `const/4` (the move-result register may be above v15), and a
 * call whose result is not used is left alone (removing it would not change anything).
 *
 * It is NOT a patch of its own: it runs inside the bytecode part of "Settings for YouTube (A6)".
 */
private val logger = Logger.getLogger("LaunchGuard")

internal class BooleanFoldRule(
    val label: String,
    val definingClass: String,
    val methodName: String,
    val value: Boolean,
)

// Options are declared at top level so that the bytecode part (which only reads them) and the named resource
// part of "Settings for YouTube (A6)" (which registers them, so they can be set from the CLI) share them.
internal val guardBypassInstantAppOption = booleanOption(
    default = true,
    name = "Guard: bypass instant app",
    description = "PackageManager.isInstantApp() always returns false.",
)

internal val guardBypassKeyguardSecureOption = booleanOption(
    default = true,
    name = "Guard: bypass keyguard secure",
    description = "KeyguardManager.isKeyguardSecure() always returns false.",
)

internal val guardBypassOverlayDetectionOption = booleanOption(
    default = true,
    name = "Guard: bypass overlay detection",
    description = "Settings.canDrawOverlays() always returns true. Turn this off if floating windows misbehave.",
)

internal val guardBypassPackageSuspendedOption = booleanOption(
    default = true,
    name = "Guard: bypass package suspended",
    description = "PackageManager.isPackageSuspended() always returns false.",
)

/**
 * Readers for the option values. They are re-pointed to the instances registered on "Settings for YouTube (A6)"
 * (see SettingsPatch.kt), so a value given on the CLI is what the bytecode half sees; until then they read the shared
 * top-level option (default value).
 */
internal object GuardBypassSettings {
    var instantApp: () -> Boolean? = { guardBypassInstantAppOption.value }
    var keyguardSecure: () -> Boolean? = { guardBypassKeyguardSecureOption.value }
    var overlayDetection: () -> Boolean? = { guardBypassOverlayDetectionOption.value }
    var packageSuspended: () -> Boolean? = { guardBypassPackageSuspendedOption.value }
}

internal fun BytecodePatchContext.applyBytecodeLaunchGuard(
    bypassInstantApp: Boolean,
    bypassKeyguardSecure: Boolean,
    bypassOverlayDetection: Boolean,
    bypassPackageSuspended: Boolean,
) {
    val rules = buildList {
        if (bypassInstantApp) {
            add(BooleanFoldRule("instant-app", "Landroid/content/pm/PackageManager;", "isInstantApp", false))
        }
        if (bypassKeyguardSecure) {
            add(BooleanFoldRule("keyguard-secure", "Landroid/app/KeyguardManager;", "isKeyguardSecure", false))
        }
        if (bypassOverlayDetection) {
            add(BooleanFoldRule("overlay-detection", "Landroid/provider/Settings;", "canDrawOverlays", true))
        }
        if (bypassPackageSuspended) {
            add(BooleanFoldRule("package-suspended", "Landroid/content/pm/PackageManager;", "isPackageSuspended", false))
        }
    }
    if (rules.isEmpty()) return

    val rulesByTarget = rules.associateBy { it.definingClass to it.methodName }
    val counts = rules.associateWith { 0 }.toMutableMap()

    fun ruleOf(instruction: Instruction): BooleanFoldRule? {
        val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: return null
        if (reference.returnType != "Z") return null
        return rulesByTarget[reference.definingClass to reference.name]
    }

    // Snapshot: getOrReplaceMutable() replaces classes inside classDefs.
    classDefs.toList().forEach { classDef ->
        // Read-only pre-filter so only the few classes that really call a target become mutable.
        val callsTarget = classDef.methods.any { method ->
            method.implementation?.instructions?.any { ruleOf(it) != null } == true
        }
        if (!callsTarget) return@forEach

        val mutableClass = classDefs.getOrReplaceMutable(classDef)
        for (method in mutableClass.methods) {
            val implementation = method.implementation ?: continue

            // One-for-one replacements keep every index valid.
            val instructions = implementation.instructions.toList()
            instructions.forEachIndexed { index, instruction ->
                val rule = ruleOf(instruction) ?: return@forEachIndexed

                val next = instructions.getOrNull(index + 1)
                if (next == null || next.opcode != Opcode.MOVE_RESULT) return@forEachIndexed

                val register = (next as OneRegisterInstruction).registerA
                method.replaceInstruction(index, "const/16 v$register, ${if (rule.value) "0x1" else "0x0"}")
                method.replaceInstruction(index + 1, "nop")
                counts[rule] = counts.getValue(rule) + 1
            }
        }
    }

    rules.forEach { rule ->
        val count = counts.getValue(rule)
        if (count > 0) {
            logger.info("Launch guard: forced $count ${rule.label} check(s) to ${rule.value}")
        } else {
            logger.info("Launch guard: no ${rule.label} checks found, nothing changed")
        }
    }
}
