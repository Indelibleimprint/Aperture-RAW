package com.example.data.presets

import com.example.data.model.ColorGradingState
import com.example.data.model.ColorWheelValue
import com.example.data.model.CurvePoint
import com.example.data.model.EditRecipe
import com.example.data.model.HslAdjustment
import com.example.data.model.PresetDefinition
import com.example.data.model.ProfileId
import com.example.data.model.ToneCurveState

object BuiltInPresets {
    val curvePresets: List<Pair<String, List<CurvePoint>>> = listOf(
        "Linear" to listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f)),
        "Medium" to listOf(
            CurvePoint(0f, 0f),
            CurvePoint(0.25f, 0.21f),
            CurvePoint(0.75f, 0.79f),
            CurvePoint(1f, 1f),
        ),
        "Strong" to listOf(
            CurvePoint(0f, 0f),
            CurvePoint(0.22f, 0.14f),
            CurvePoint(0.78f, 0.87f),
            CurvePoint(1f, 1f),
        ),
        "Matte" to listOf(
            CurvePoint(0f, 0.08f),
            CurvePoint(0.25f, 0.24f),
            CurvePoint(0.75f, 0.76f),
            CurvePoint(1f, 0.94f),
        ),
        "Film S" to listOf(
            CurvePoint(0f, 0.04f),
            CurvePoint(0.28f, 0.22f),
            CurvePoint(0.72f, 0.80f),
            CurvePoint(1f, 0.96f),
        ),
    )

    val all: List<PresetDefinition> = listOf(
        PresetDefinition(
            id = "preset_pixel_punch",
            name = "Pixel Pop",
            category = "Color",
            recipe = EditRecipe(
                profile = ProfileId.PIXEL_NEUTRAL,
                contrast = 18f,
                highlights = -24f,
                shadows = 28f,
                whites = 14f,
                blacks = -12f,
                vibrance = 22f,
                clarity = 16f,
                texture = 12f,
                sharpening = 25f,
            ),
        ),
        PresetDefinition(
            id = "preset_portra_warm",
            name = "Warm Portra",
            category = "Film",
            recipe = EditRecipe(
                profile = ProfileId.PORTRA,
                exposure = 0.2f,
                contrast = -10f,
                highlights = -20f,
                shadows = 24f,
                temperature = 16f,
                tint = 6f,
                vibrance = 10f,
                saturation = -8f,
                curve = ToneCurveState(
                    rgbPoints = listOf(
                        CurvePoint(0f, 0.05f),
                        CurvePoint(0.25f, 0.24f),
                        CurvePoint(0.75f, 0.78f),
                        CurvePoint(1f, 0.96f),
                    ),
                ),
                hsl = List(8) { idx ->
                    when (idx) {
                        1 -> HslAdjustment(hue = 4f, saturation = -8f, luminance = 12f) // Orange skin
                        3 -> HslAdjustment(hue = -18f, saturation = -26f, luminance = -8f) // Greens
                        5 -> HslAdjustment(hue = -10f, saturation = -16f, luminance = 8f) // Blues
                        else -> HslAdjustment()
                    }
                },
                grainAmount = 14f,
            ),
        ),
        PresetDefinition(
            id = "preset_cinestill",
            name = "Neon Tungsten",
            category = "Cinematic",
            recipe = EditRecipe(
                profile = ProfileId.CINESTILL,
                contrast = 20f,
                highlights = -30f,
                shadows = 16f,
                blacks = -14f,
                temperature = -22f,
                tint = 10f,
                vibrance = 24f,
                clarity = 18f,
                colorGrading = ColorGradingState(
                    shadows = ColorWheelValue(hue = 202f, saturation = 28f, luminance = -6f),
                    highlights = ColorWheelValue(hue = 38f, saturation = 22f, luminance = 4f),
                    blending = 60f,
                ),
                grainAmount = 22f,
                vignetteAmount = -24f,
            ),
        ),
        PresetDefinition(
            id = "preset_golden_hour",
            name = "Golden Hour",
            category = "Warm",
            recipe = EditRecipe(
                profile = ProfileId.GOLDEN_HOUR,
                exposure = 0.15f,
                highlights = -32f,
                shadows = 30f,
                temperature = 28f,
                tint = 12f,
                vibrance = 20f,
                dehaze = 12f,
                colorGrading = ColorGradingState(
                    shadows = ColorWheelValue(hue = 24f, saturation = 14f),
                    highlights = ColorWheelValue(hue = 42f, saturation = 26f, luminance = 8f),
                ),
            ),
        ),
        PresetDefinition(
            id = "preset_matte_editorial",
            name = "Matte Editorial",
            category = "Film",
            recipe = EditRecipe(
                profile = ProfileId.MATTE_EDITORIAL,
                contrast = -14f,
                highlights = -25f,
                shadows = 34f,
                whites = -12f,
                saturation = -18f,
                vibrance = 14f,
                curve = ToneCurveState(
                    rgbPoints = listOf(
                        CurvePoint(0f, 0.10f),
                        CurvePoint(0.28f, 0.27f),
                        CurvePoint(0.75f, 0.75f),
                        CurvePoint(1f, 0.92f),
                    ),
                ),
                grainAmount = 18f,
            ),
        ),
        PresetDefinition(
            id = "preset_teal_orange",
            name = "Teal & Amber",
            category = "Cinematic",
            recipe = EditRecipe(
                profile = ProfileId.VIVID,
                contrast = 22f,
                highlights = -18f,
                shadows = 14f,
                clarity = 22f,
                dehaze = 14f,
                hsl = List(8) { idx ->
                    when (idx) {
                        1 -> HslAdjustment(hue = -6f, saturation = 24f, luminance = 6f)
                        4 -> HslAdjustment(hue = 12f, saturation = 28f, luminance = -8f)
                        5 -> HslAdjustment(hue = -24f, saturation = 20f, luminance = -16f)
                        else -> HslAdjustment()
                    }
                },
                colorGrading = ColorGradingState(
                    shadows = ColorWheelValue(hue = 192f, saturation = 30f),
                    highlights = ColorWheelValue(hue = 32f, saturation = 24f),
                ),
            ),
        ),
        PresetDefinition(
            id = "preset_noir_bw",
            name = "Noir Silver",
            category = "B&W",
            recipe = EditRecipe(
                profile = ProfileId.NOIR_BW,
                isBlackAndWhite = true,
                contrast = 42f,
                highlights = -22f,
                shadows = -16f,
                whites = 28f,
                blacks = -30f,
                clarity = 34f,
                dehaze = 20f,
                grainAmount = 26f,
                vignetteAmount = -32f,
            ),
        ),
        PresetDefinition(
            id = "preset_soft_bw",
            name = "Soft Mono",
            category = "B&W",
            recipe = EditRecipe(
                profile = ProfileId.NOIR_BW,
                isBlackAndWhite = true,
                exposure = 0.25f,
                contrast = -8f,
                highlights = -18f,
                shadows = 28f,
                curve = ToneCurveState(
                    rgbPoints = listOf(
                        CurvePoint(0f, 0.06f),
                        CurvePoint(0.25f, 0.24f),
                        CurvePoint(0.75f, 0.77f),
                        CurvePoint(1f, 0.95f),
                    ),
                ),
                grainAmount = 16f,
            ),
        ),
    )
}
