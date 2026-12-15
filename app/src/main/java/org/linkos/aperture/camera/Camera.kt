/*
 * SPDX-FileCopyrightText: 2022-2024 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.linkos.aperture.camera

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.util.Range
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalZeroShutterLag
import androidx.camera.video.Recorder
import androidx.lifecycle.LiveData
import org.linkos.aperture.ext.getSupportedModes
import org.linkos.aperture.models.CameraFacing
import org.linkos.aperture.models.CameraMode
import org.linkos.aperture.models.ColorCorrectionAberrationMode
import org.linkos.aperture.models.DistortionCorrectionMode
import org.linkos.aperture.models.EdgeMode
import org.linkos.aperture.models.FlashMode
import org.linkos.aperture.models.FrameRate
import org.linkos.aperture.models.HotPixelMode
import org.linkos.aperture.models.NoiseReductionMode
import org.linkos.aperture.models.ShadingMode
import org.linkos.aperture.models.VideoDynamicRange
import org.linkos.aperture.models.VideoQualityInfo
import org.linkos.aperture.models.VideoStabilizationMode
import org.linkos.aperture.viewmodels.CameraViewModel

/**
 * Class representing a device camera
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class, ExperimentalZeroShutterLag::class)
class Camera(cameraInfo: CameraInfo, model: CameraViewModel) : BaseCamera(cameraInfo) {
    override val cameraSelector: CameraSelector = cameraInfo.cameraSelector

    val exposureCompensationRange: Range<Int> = cameraInfo.exposureState.exposureCompensationRange
    private val hasFlashUnit = cameraInfo.hasFlashUnit()

    private val physicalCameras = cameraInfo.physicalCameraInfos.map {
        PhysicalCamera(it)
    }
    val isLogical = physicalCameras.size > 1

    val intrinsicZoomRatio = cameraInfo.intrinsicZoomRatio
    val logicalZoomRatios = model.getLogicalZoomRatios(cameraId)

    private val supportedVideoFrameRates = cameraInfo.supportedFrameRateRanges.mapNotNull {
        FrameRate.fromRange(it)
    }.toSet()

    private val videoCapabilities = Recorder.getVideoCapabilities(cameraInfo)

    private val supportedVideoDynamicRanges = videoCapabilities.supportedDynamicRanges.map {
        VideoDynamicRange.fromDynamicRange(it)
    }

    private val videoQualityForDynamicRanges = supportedVideoDynamicRanges.associateWith {
        videoCapabilities.getSupportedQualities(it.dynamicRange)
    }

    val supportedVideoQualities =
        videoQualityForDynamicRanges.values.flatten().toSet().associateWith {
            VideoQualityInfo(
                it,
                supportedVideoFrameRates.toMutableSet().apply {
                    for ((frameRate, remove) in model.getAdditionalVideoFrameRates(
                        cameraId, it
                    )) {
                        if (remove) {
                            remove(frameRate)
                        } else {
                            add(frameRate)
                        }
                    }
                }.toSet(),
                videoQualityForDynamicRanges.entries.filter { dynamicRangeToQualities ->
                    dynamicRangeToQualities.value.contains(it)
                }.map { dynamicRangeToQualities -> dynamicRangeToQualities.key }.toSet()
            )
        }

    val supportsVideoRecording = supportedVideoQualities.isNotEmpty()

    val supportedExtensionModes = model.extensionsManager.getSupportedModes(cameraSelector)

    val supportedVideoStabilizationModes = mutableListOf(VideoStabilizationMode.OFF).apply {
        val availableVideoStabilizationModes = camera2CameraInfo.getCameraCharacteristic(
            CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES
        ) ?: IntArray(0)

        if (
            availableVideoStabilizationModes.contains(
                CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
            )
        ) {
            add(VideoStabilizationMode.ON)
        }
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            availableVideoStabilizationModes.contains(
                CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
            )
        ) {
            add(VideoStabilizationMode.ON_PREVIEW)
        }
    }.toList()

    val supportsZsl = cameraInfo.isZslSupported

    val cameraState: LiveData<androidx.camera.core.CameraState> = cameraInfo.cameraState

    val supportedEdgeModes = mutableSetOf<EdgeMode>().apply {
        val availableEdgeModes = camera2CameraInfo.getCameraCharacteristic(
            CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES
        ) ?: IntArray(0)

        availableEdgeModes.toSet().mapNotNullTo(this) {
            when (it) {
                CameraCharacteristics.EDGE_MODE_OFF -> EdgeMode.OFF
                CameraCharacteristics.EDGE_MODE_FAST -> EdgeMode.FAST
                CameraCharacteristics.EDGE_MODE_HIGH_QUALITY -> EdgeMode.HIGH_QUALITY
                CameraCharacteristics.EDGE_MODE_ZERO_SHUTTER_LAG -> EdgeMode.ZERO_SHUTTER_LAG
                else -> null
            }
        }
    }.toSet()

    val supportedNoiseReductionModes = mutableSetOf<NoiseReductionMode>().apply {
        val availableNoiseReductionModes = camera2CameraInfo.getCameraCharacteristic(
            CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES
        ) ?: IntArray(0)

        availableNoiseReductionModes.toSet().mapNotNullTo(this) {
            when (it) {
                CameraCharacteristics.NOISE_REDUCTION_MODE_OFF -> NoiseReductionMode.OFF
                CameraCharacteristics.NOISE_REDUCTION_MODE_FAST -> NoiseReductionMode.FAST
                CameraCharacteristics.NOISE_REDUCTION_MODE_HIGH_QUALITY ->
                    NoiseReductionMode.HIGH_QUALITY

                CameraCharacteristics.NOISE_REDUCTION_MODE_MINIMAL -> NoiseReductionMode.MINIMAL
                CameraCharacteristics.NOISE_REDUCTION_MODE_ZERO_SHUTTER_LAG ->
                    NoiseReductionMode.ZERO_SHUTTER_LAG

                else -> null
            }
        }
    }.toSet()

    val supportedShadingModes = mutableSetOf<ShadingMode>().apply {
        val availableShadingModes = camera2CameraInfo.getCameraCharacteristic(
            CameraCharacteristics.SHADING_AVAILABLE_MODES
        ) ?: IntArray(0)

        availableShadingModes.toSet().mapNotNullTo(this) {
            when (it) {
                CameraCharacteristics.SHADING_MODE_OFF -> ShadingMode.OFF
                CameraCharacteristics.SHADING_MODE_FAST -> ShadingMode.FAST
                CameraCharacteristics.SHADING_MODE_HIGH_QUALITY -> ShadingMode.HIGH_QUALITY
                else -> null
            }
        }
    }.toSet()

    val supportedColorCorrectionAberrationModes =
        mutableSetOf<ColorCorrectionAberrationMode>().apply {
            val availableColorCorrectionAberrationModes = camera2CameraInfo.getCameraCharacteristic(
                CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES
            ) ?: IntArray(0)

            availableColorCorrectionAberrationModes.toSet().mapNotNullTo(this) {
                when (it) {
                    CameraCharacteristics.COLOR_CORRECTION_ABERRATION_MODE_OFF ->
                        ColorCorrectionAberrationMode.OFF

                    CameraCharacteristics.COLOR_CORRECTION_ABERRATION_MODE_FAST ->
                        ColorCorrectionAberrationMode.FAST

                    CameraCharacteristics.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY ->
                        ColorCorrectionAberrationMode.HIGH_QUALITY

                    else -> null
                }
            }
        }.toSet()

    val supportedDistortionCorrectionModes = mutableSetOf<DistortionCorrectionMode>().apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val availableDistortionCorrectionModes = camera2CameraInfo.getCameraCharacteristic(
                CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES
            ) ?: IntArray(0)

            availableDistortionCorrectionModes.toSet().mapNotNullTo(this) {
                when (it) {
                    CameraCharacteristics.DISTORTION_CORRECTION_MODE_OFF ->
                        DistortionCorrectionMode.OFF

                    CameraCharacteristics.DISTORTION_CORRECTION_MODE_FAST ->
                        DistortionCorrectionMode.FAST

                    CameraCharacteristics.DISTORTION_CORRECTION_MODE_HIGH_QUALITY ->
                        DistortionCorrectionMode.HIGH_QUALITY

                    else -> null
                }
            }
        }
    }.toSet()

    val supportedHotPixelModes = mutableSetOf<HotPixelMode>().apply {
        val availableHotPixelModes = camera2CameraInfo.getCameraCharacteristic(
            CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES
        ) ?: IntArray(0)

        availableHotPixelModes.toSet().mapNotNullTo(this) {
            when (it) {
                CameraCharacteristics.HOT_PIXEL_MODE_OFF -> HotPixelMode.OFF
                CameraCharacteristics.HOT_PIXEL_MODE_FAST -> HotPixelMode.FAST
                CameraCharacteristics.HOT_PIXEL_MODE_HIGH_QUALITY -> HotPixelMode.HIGH_QUALITY
                else -> null
            }
        }
    }.toSet()

    /**
     * The supported flash modes of this camera.
     * Keep in mind that support also depends on the camera mode used.
     */
    val supportedFlashModes = mutableSetOf(
        FlashMode.OFF,
    ).apply {
        if (hasFlashUnit) {
            add(FlashMode.AUTO)
            add(FlashMode.ON)
            add(FlashMode.TORCH)
        }

        if (cameraFacing == CameraFacing.FRONT) {
            add(FlashMode.SCREEN)
        }
    }

    fun supportsExtensionMode(extensionMode: Int): Boolean {
        return supportedExtensionModes.contains(extensionMode)
    }

    fun supportsCameraMode(cameraMode: CameraMode): Boolean {
        return when (cameraMode) {
            CameraMode.VIDEO -> supportsVideoRecording
            else -> true
        }
    }
}
