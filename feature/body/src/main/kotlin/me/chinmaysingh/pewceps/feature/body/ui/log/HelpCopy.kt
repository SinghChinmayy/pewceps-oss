package me.chinmaysingh.pewceps.feature.body.ui.log

import androidx.annotation.StringRes
import me.chinmaysingh.pewceps.feature.body.R
import me.chinmaysingh.pewceps.feature.body.ui.format.SiteGroup

internal class HelpEntry(@StringRes val name: Int, @StringRes val text: Int)

/** One group's help: an optional shared line, then one entry per site. */
internal class HelpContent(@StringRes val intro: Int?, val entries: List<HelpEntry>)

internal fun helpFor(group: SiteGroup): HelpContent = when (group) {
    SiteGroup.WEIGHT_AND_BODY_FAT -> HelpContent(
        intro = null,
        entries = listOf(
            HelpEntry(R.string.help_weight_name, R.string.help_weight_text),
            HelpEntry(R.string.help_body_fat_name, R.string.help_body_fat_text),
        ),
    )
    SiteGroup.TORSO -> HelpContent(
        intro = R.string.help_torso_intro,
        entries = listOf(
            HelpEntry(R.string.help_neck_name, R.string.help_neck_text),
            HelpEntry(R.string.help_shoulder_name, R.string.help_shoulder_text),
            HelpEntry(R.string.help_chest_name, R.string.help_chest_text),
            HelpEntry(R.string.help_waist_name, R.string.help_waist_text),
            HelpEntry(R.string.help_hip_name, R.string.help_hip_text),
        ),
    )
    SiteGroup.ARMS -> HelpContent(
        intro = R.string.help_arms_intro,
        entries = listOf(
            HelpEntry(R.string.help_biceps_name, R.string.help_biceps_text),
            HelpEntry(R.string.help_forearm_name, R.string.help_forearm_text),
        ),
    )
    SiteGroup.LEGS -> HelpContent(
        intro = R.string.help_legs_intro,
        entries = listOf(
            HelpEntry(R.string.help_thigh_name, R.string.help_thigh_text),
            HelpEntry(R.string.help_calf_name, R.string.help_calf_text),
        ),
    )
}
