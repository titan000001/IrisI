// SPDX-License-Identifier: GPL-3.0-or-later
package dev.iris.camera

import android.media.MediaFormat

/** LOG uses the SDR carrier. Its identity additionally requires a confirmed GPU grade. */
internal data class EncodedVideoProfile(val standard: Int, val transfer: Int) {
    companion object {
        val sdr = EncodedVideoProfile(MediaFormat.COLOR_STANDARD_BT709, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        val hlg = EncodedVideoProfile(MediaFormat.COLOR_STANDARD_BT2020, MediaFormat.COLOR_TRANSFER_HLG)

        fun forProfile(profile: ColorProfile) = if (profile == ColorProfile.HLG_10BIT) hlg else sdr
    }
}
