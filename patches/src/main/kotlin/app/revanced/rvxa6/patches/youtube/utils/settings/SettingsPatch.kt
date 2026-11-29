package app.revanced.rvxa6.patches.youtube.utils.settings

import app.revanced.patcher.extensions.addInstructionsWithLabels
import app.revanced.patcher.extensions.getInstruction
import app.revanced.patcher.patch.BytecodePatchContext
import app.revanced.patcher.patch.booleanOption
import app.revanced.patcher.patch.bytecodePatch
import app.revanced.patcher.patch.resourcePatch
import app.revanced.patcher.patch.stringOption
import app.revanced.rvxa6.patches.shared.extension.Constants.EXTENSION_THEME_UTILS_CLASS_DESCRIPTOR
import app.revanced.rvxa6.patches.shared.extension.Constants.EXTENSION_UTILS_CLASS_DESCRIPTOR
import app.revanced.rvxa6.patches.shared.mainactivity.injectConstructorMethodCall
import app.revanced.rvxa6.patches.shared.mainactivity.injectOnCreateMethodCall
import app.revanced.rvxa6.patches.shared.settings.baseSettingsPatch
import app.revanced.rvxa6.patches.youtube.utils.compatibility.Constants.COMPATIBLE_PACKAGE
import app.revanced.rvxa6.patches.youtube.utils.extension.Constants.PATCH_STATUS_CLASS_DESCRIPTOR
import app.revanced.rvxa6.patches.youtube.utils.extension.Constants.UTILS_PATH
import app.revanced.rvxa6.patches.youtube.utils.extension.sharedExtensionPatch
import app.revanced.rvxa6.patches.youtube.utils.fix.attributes.themeAttributesPatch
import app.revanced.rvxa6.patches.youtube.utils.fix.cairo.cairoFragmentPatch
import app.revanced.rvxa6.patches.youtube.utils.fix.playbackspeed.playbackSpeedWhilePlayingPatch
import app.revanced.rvxa6.patches.youtube.utils.fix.splash.darkModeSplashScreenPatch
import app.revanced.rvxa6.patches.youtube.utils.mainactivity.mainActivityResolvePatch
import app.revanced.rvxa6.patches.youtube.utils.patch.PatchList.SETTINGS_FOR_YOUTUBE
import app.revanced.rvxa6.patches.youtube.utils.playservice.is_19_15_or_greater
import app.revanced.rvxa6.patches.youtube.utils.playservice.versionCheckPatch
import app.revanced.rvxa6.patches.youtube.utils.resourceid.sharedResourceIdPatch
import app.revanced.rvxa6.util.ResourceGroup
import app.revanced.rvxa6.util.addInstructionsAtControlFlowLabel
import app.revanced.rvxa6.util.className
import app.revanced.rvxa6.util.copyResources
import app.revanced.rvxa6.util.copyXmlNode
import app.revanced.rvxa6.util.findFreeRegister
import app.revanced.rvxa6.util.findInstructionIndicesReversedOrThrow
import app.revanced.rvxa6.util.findMethodOrThrow
import app.revanced.rvxa6.util.fingerprint.methodOrThrow
import app.revanced.rvxa6.util.fingerprint.mutableClassOrThrow
import app.revanced.rvxa6.util.hookClassHierarchy
import app.revanced.rvxa6.util.indexOfFirstInstruction
import app.revanced.rvxa6.util.removeStringsElements
import app.revanced.rvxa6.util.returnEarly
import app.revanced.rvxa6.util.valueOrThrow
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.util.MethodUtil
import org.w3c.dom.Element
import java.nio.file.Files

private const val EXTENSION_INITIALIZATION_CLASS_DESCRIPTOR =
    "$UTILS_PATH/InitializationPatch;"

private const val EXTENSION_THEME_METHOD_DESCRIPTOR =
    "$EXTENSION_THEME_UTILS_CLASS_DESCRIPTOR->updateLightDarkModeStatus(Ljava/lang/Enum;)V"

private lateinit var bytecodeContext: BytecodePatchContext

internal fun getBytecodeContext() = bytecodeContext

private var targetActivityClassName = ""

private val settingsBytecodePatch = bytecodePatch(
    description = "settingsBytecodePatch"
) {
    dependsOn(
        sharedExtensionPatch,
        sharedResourceIdPatch,
        mainActivityResolvePatch,
        versionCheckPatch,
        baseSettingsPatch,
    )

    // A classes.dex from CoreLibraryDesugaring
    // needed for Android 6.0 support
    // but there is no proper place to merge this extension, so merge it in Settings patch
    extendWith("extensions/rvxa6-desugarlib.rve")

    apply {
        bytecodeContext = this

        val targetActivityFingerprint = if (is_19_15_or_greater)
            proxyBillingActivityV2OnCreateFingerprint
        else
            licenseMenuActivityOnCreateFingerprint

        val hostActivityClass = settingsHostActivityOnCreateFingerprint.mutableClassOrThrow()
        val targetActivityClass = targetActivityFingerprint.mutableClassOrThrow()

        hookClassHierarchy(
            hostActivityClass,
            targetActivityClass
        )

        targetActivityClass.methods.forEach { method ->
            method.apply {
                if (!MethodUtil.isConstructor(method) && returnType == "V") {
                    val insertIndex =
                        indexOfFirstInstruction(Opcode.INVOKE_SUPER) + 1
                    if (insertIndex > 0) {
                        val freeRegister = findFreeRegister(insertIndex)

                        addInstructionsWithLabels(
                            insertIndex, """
                                invoke-virtual {p0}, ${hostActivityClass.type}->isInitialized()Z
                                move-result v$freeRegister
                                if-eqz v$freeRegister, :ignore
                                return-void
                                :ignore
                                nop
                                """
                        )
                    }
                }
            }
        }

        targetActivityClassName = targetActivityClass.type.className
        findMethodOrThrow(PATCH_STATUS_CLASS_DESCRIPTOR) {
            name == "TargetActivityClass"
        }.returnEarly(targetActivityClassName)

        // apply the current theme of the settings page
        themeSetterSystemFingerprint.methodOrThrow().apply {
            findInstructionIndicesReversedOrThrow(Opcode.RETURN_OBJECT).forEach { index ->
                val register = getInstruction<OneRegisterInstruction>(index).registerA

                addInstructionsAtControlFlowLabel(
                    index,
                    "invoke-static { v$register }, $EXTENSION_THEME_METHOD_DESCRIPTOR"
                )
            }
        }

        injectOnCreateMethodCall(
            EXTENSION_INITIALIZATION_CLASS_DESCRIPTOR,
            "setExtendedUtils"
        )
        injectOnCreateMethodCall(
            EXTENSION_INITIALIZATION_CLASS_DESCRIPTOR,
            "onCreate"
        )
        injectConstructorMethodCall(
            EXTENSION_UTILS_CLASS_DESCRIPTOR,
            "setActivity"
        )

        // launch guard (bytecode half, see LaunchGuardBytecode.kt)
        applyBytecodeLaunchGuard(
            bypassInstantApp = GuardBypassSettings.instantApp() == true,
            bypassKeyguardSecure = GuardBypassSettings.keyguardSecure() == true,
            bypassOverlayDetection = GuardBypassSettings.overlayDetection() == true,
            bypassPackageSuspended = GuardBypassSettings.packageSuspended() == true,
        )
    }
}

private const val DEFAULT_ELEMENT = "@string/parent_tools_key"
private const val DEFAULT_LABEL = "RVX"

private val SETTINGS_ELEMENTS_MAP = mapOf(
    "Parent settings" to DEFAULT_ELEMENT,
    "General" to "@string/general_key",
    "Account" to "@string/account_switcher_key",
    "Data saving" to "@string/data_saving_settings_key",
    "Autoplay" to "@string/auto_play_key",
    "Video quality preferences" to "@string/video_quality_settings_key",
    "Background" to "@string/offline_key",
    "Watch on TV" to "@string/pair_with_tv_key",
    "Manage all history" to "@string/history_key",
    "Your data in YouTube" to "@string/your_data_key",
    "Privacy" to "@string/privacy_key",
    "History & privacy" to "@string/privacy_key",
    "Try experimental new features" to "@string/premium_early_access_browse_page_key",
    "Purchases and memberships" to "@string/subscription_product_setting_key",
    "Billing & payments" to "@string/billing_and_payment_key",
    "Billing and payments" to "@string/billing_and_payment_key",
    "Notifications" to "@string/notification_key",
    "Connected apps" to "@string/connected_accounts_browse_page_key",
    "Live chat" to "@string/live_chat_key",
    "Captions" to "@string/captions_key",
    "Accessibility" to "@string/accessibility_settings_key",
    "About" to "@string/about_key"
)

private lateinit var settingsLabel: String

val settingsPatch = resourcePatch(
    name = SETTINGS_FOR_YOUTUBE.patchName,
    description = SETTINGS_FOR_YOUTUBE.summary
) {
    compatibleWith(COMPATIBLE_PACKAGE)

    dependsOn(
        settingsBytecodePatch,
        cairoFragmentPatch,
        darkModeSplashScreenPatch,
        playbackSpeedWhilePlayingPatch,
        themeAttributesPatch,
    )

    val insertPosition = stringOption(
        default = DEFAULT_ELEMENT,
        values = SETTINGS_ELEMENTS_MAP,
        name = "Insert position",
        description = "The settings menu name that the RVX settings menu should be above.",
        required = true,
    )

    val rvxSettingsLabel = stringOption(
        default = DEFAULT_LABEL,
        values = mapOf(
            "ReVanced Extended" to "ReVanced Extended",
            "RVX" to DEFAULT_LABEL,
        ),
        name = "RVX settings label",
        description = "The name of the RVX settings menu.",
        required = true,
    )

    // ---- Launch guard (manifest tweaks that keep the patched app from failing at start-up) ----
    val guardClearSplitMetadata by booleanOption(
        default = true,
        name = "Guard: clear split metadata",
        description = "Removes split-install attributes and Play Store split metadata from the manifest.",
    )

    val guardRepairExportFlags by booleanOption(
        default = true,
        name = "Guard: repair export flags",
        description = "Adds the missing android:exported flag to components with an intent filter.",
    )

    val guardRelaxRequiredLibraries by booleanOption(
        default = true,
        name = "Guard: relax required libraries",
        description = "Sets android:required=false on every <uses-library> and <uses-native-library>.",
    )

    val guardUnmarkTestOnly by booleanOption(
        default = true,
        name = "Guard: unmark test only",
        description = "Removes android:testOnly from the manifest.",
    )

    val guardExtractNativeLibs by booleanOption(
        default = true,
        name = "Guard: extract native libs",
        description = "Sets android:extractNativeLibs=true so native libraries are extracted at install time.",
    )

    val guardDisableHeapPointerTagging by booleanOption(
        default = true,
        name = "Guard: disable heap pointer tagging",
        description = "Sets android:allowNativeHeapPointerTagging=false (Android 11+).",
    )

    val guardVmSafeMode by booleanOption(
        default = true,
        name = "Guard: VM safe mode",
        description = "Sets android:vmSafeMode=true: the app runs without AOT/JIT optimizations. " +
                "Stabilizes apps that crash because of the compiler, but is slower. Turn it off once the app is stable.",
    )

    val guardRelaxHardwareFeatures by booleanOption(
        default = true,
        name = "Guard: relax hardware features",
        description = "Sets android:required=false on every <uses-feature>.",
    )

    val guardRemoveAdServicesEntries by booleanOption(
        default = true,
        name = "Guard: remove ad services entries",
        description = "Removes AdServices / ad-id permissions and their config metadata from the manifest.",
    )

    // Options of the bytecode half of the launch guard: declared in LaunchGuardBytecode.kt, registered here so they are
    // visible on this named patch.
    val guardBypassInstantApp by guardBypassInstantAppOption()
    val guardBypassKeyguardSecure by guardBypassKeyguardSecureOption()
    val guardBypassOverlayDetection by guardBypassOverlayDetectionOption()
    val guardBypassPackageSuspended by guardBypassPackageSuspendedOption()
    GuardBypassSettings.instantApp = { guardBypassInstantApp }
    GuardBypassSettings.keyguardSecure = { guardBypassKeyguardSecure }
    GuardBypassSettings.overlayDetection = { guardBypassOverlayDetection }
    GuardBypassSettings.packageSuspended = { guardBypassPackageSuspended }

    val guardAllowClearUserData by booleanOption(
        default = true,
        name = "Guard: allow clearing app data",
        description = "Sets android:allowClearUserData=true.",
    )

    apply {
        /**
         * check patch options
         */
        settingsLabel = rvxSettingsLabel
            .valueOrThrow()

        val insertKey = insertPosition
            .valueOrThrow()

        ResourceUtils.setContext(this)

        /**
         * launch guard (manifest only)
         */
        applyLaunchGuard(
            LaunchGuardConfig(
                clearSplitMetadata = guardClearSplitMetadata == true,
                repairExportFlags = guardRepairExportFlags == true,
                relaxRequiredLibraries = guardRelaxRequiredLibraries == true,
                unmarkTestOnly = guardUnmarkTestOnly == true,
                extractNativeLibs = guardExtractNativeLibs == true,
                disableHeapPointerTagging = guardDisableHeapPointerTagging == true,
                vmSafeMode = guardVmSafeMode == true,
                relaxHardwareFeatures = guardRelaxHardwareFeatures == true,
                removeAdServicesEntries = guardRemoveAdServicesEntries == true,
                allowClearUserData = guardAllowClearUserData == true,
            )
        )

        /**
         * remove strings duplicated with RVX resources
         *
         * YouTube does not provide translations for these strings.
         * That's why it's been added to RVX resources.
         * This string also exists in RVX resources, so it must be removed to avoid being duplicated.
         */
        removeStringsElements(
            arrayOf("values"),
            arrayOf(
                "accessibility_settings_edu_opt_in_text",
                "accessibility_settings_edu_opt_out_text"
            )
        )

        /**
         * copy arrays, strings and preference
         */
        arrayOf(
            "arrays.xml",
            "dimens.xml",
            "strings.xml",
            "styles.xml"
        ).forEach { xmlFile ->
            copyXmlNode("youtube/settings/host", "values/$xmlFile", "resources")
        }

        val valuesV21Directory = get("res").resolve("values-v21")
        if (!valuesV21Directory.isDirectory)
            valuesV21Directory.mkdirs()

        copyResources(
            "youtube/settings",
            ResourceGroup(
                "values-v21",
                "strings.xml"
            )
        )

        arrayOf(
            ResourceGroup(
                "drawable",
                "revanced_settings_arrow_time.xml",
                "revanced_settings_circle_background.xml",
                "revanced_settings_cursor.xml",
                "revanced_settings_custom_checkmark.xml",
                "revanced_settings_rounded_corners_background.xml",
                "revanced_settings_search_icon.xml",
                "revanced_settings_toolbar_arrow_left.xml",
            ),
            ResourceGroup(
                "layout",
                "revanced_color_dot_widget.xml",
                "revanced_color_picker.xml",
                "revanced_custom_list_item_checked.xml",
                "revanced_preference_with_icon_no_search_result.xml",
                "revanced_search_suggestion_item.xml",
                "revanced_settings_preferences_category.xml",
                "revanced_settings_with_toolbar.xml",
            ),
            ResourceGroup(
                "menu",
                "revanced_search_menu.xml",
            ),
            ResourceGroup(
                "xml",
                "revanced_prefs.xml",
            ),
            ResourceGroup(
                "values",
                "kitadai31_strings.xml",
            )
        ).forEach { resourceGroup ->
            copyResources("youtube/settings", resourceGroup)
        }

        /**
         * initialize ReVanced Extended Settings
         */
        ResourceUtils.addPreferenceFragment(
            "revanced_extended_settings",
            insertKey,
            targetActivityClassName,
        )

        /**
         * remove ReVanced Extended Settings divider
         */
        document("res/values/styles.xml").use { document ->
            val themeNames = arrayOf("Theme.YouTube.Settings", "Theme.YouTube.Settings.Dark")
            with(document) {
                val resourcesNode = documentElement
                val childNodes = resourcesNode.childNodes

                for (i in 0 until childNodes.length) {
                    val node = childNodes.item(i) as? Element ?: continue

                    if (node.getAttribute("name") in themeNames) {
                        val newElement = createElement("item").apply {
                            setAttribute("name", "android:listDivider")
                            appendChild(createTextNode("@null"))
                        }
                        node.appendChild(newElement)
                    }
                }
            }
        }
    }

    afterDependents {
        /**
         * change RVX settings menu name
         * since it must be invoked after the Translations patch, it must be the last in the order.
         */
        if (settingsLabel != DEFAULT_LABEL) {
            removeStringsElements(
                arrayOf("revanced_extended_settings_title")
            )
            document("res/values/strings.xml").use { document ->
                mapOf(
                    "revanced_extended_settings_title" to settingsLabel
                ).forEach { (k, v) ->
                    val stringElement = document.createElement("string")

                    stringElement.setAttribute("name", k)
                    stringElement.textContent = v

                    document.getElementsByTagName("resources").item(0)
                        .appendChild(stringElement)
                }
            }
        }
    }
}
