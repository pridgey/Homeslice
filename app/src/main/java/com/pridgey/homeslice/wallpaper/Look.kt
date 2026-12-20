package com.pridgey.homeslice.wallpaper

import org.json.JSONObject

/** One-tap colour looks for a wallpaper. All are colour matrices, so they cost nothing to draw. */
enum class Effect(val label: String) {
    NONE("Original"),
    VIVID("Vivid"),
    WARM("Warm"),
    COOL("Cool"),
    FADE("Fade"),
    MONO("Mono"),
    NOIR("Noir"),
    SEPIA("Sepia"),
    VINTAGE("Vintage"),
    DUOTONE("Duotone"),
    NIGHT("Night"),
}

/** Which screen shape a framing is for, so each screen can show the part of the photo it suits. */
enum class Shape(val label: String) {
    TALL("Cover screen"),
    SQUARE("Inner screen"),
    WIDE("Landscape");

    companion object {
        fun of(width: Int, height: Int): Shape {
            val a = width.toFloat() / height.coerceAtLeast(1)
            return when {
                a < 0.72f -> TALL
                a <= 1.02f -> SQUARE
                else -> WIDE
            }
        }
    }
}

/**
 * Where the picture sits on one screen shape: [zoom] 1 fills the screen, more zooms in; [x] and
 * [y] run -1..1 across the room the zoom leaves (0 is centred).
 */
data class Frame(val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    fun toJson() = JSONObject().put("z", zoom.toDouble()).put("x", x.toDouble()).put("y", y.toDouble())

    companion object {
        fun fromJson(o: JSONObject) = Frame(o.optDouble("z", 1.0).toFloat(), o.optDouble("x", 0.0).toFloat(), o.optDouble("y", 0.0).toFloat())
    }
}

/**
 * How a wallpaper is shown: a colour look, fine adjustments, softening and texture, a fade at
 * the edges for readable text, its own dim, and a framing for each screen shape.
 */
data class Look(
    val effect: Effect = Effect.NONE,
    /** How strongly the effect is applied, 0..1. */
    val amount: Float = 1f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    /** -1 cooler … +1 warmer. */
    val warmth: Float = 0f,
    /** Softening, 0..1. */
    val blur: Float = 0f,
    val vignette: Float = 0f,
    val grain: Float = 0f,
    /** A dark fade at the top and bottom, behind the clock and the dock area. */
    val scrim: Float = 0f,
    /** Overrides the shared dim when set. */
    val dim: Float? = null,
    val frames: Map<Shape, Frame> = emptyMap(),
) {
    fun frame(shape: Shape): Frame = frames[shape] ?: Frame()

    fun withFrame(shape: Shape, f: Frame) = copy(frames = frames + (shape to f))

    /** The colour part only (what "Apply look to all" copies; framing stays with each photo). */
    fun colourOnly() = copy(frames = emptyMap())

    val isDefault: Boolean get() = this == Look()

    fun toJson(): JSONObject = JSONObject().apply {
        if (effect != Effect.NONE) put("fx", effect.name)
        if (amount != 1f) put("amt", amount.toDouble())
        if (brightness != 0f) put("br", brightness.toDouble())
        if (contrast != 1f) put("ct", contrast.toDouble())
        if (saturation != 1f) put("sat", saturation.toDouble())
        if (warmth != 0f) put("warm", warmth.toDouble())
        if (blur != 0f) put("blur", blur.toDouble())
        if (vignette != 0f) put("vig", vignette.toDouble())
        if (grain != 0f) put("grain", grain.toDouble())
        if (scrim != 0f) put("scrim", scrim.toDouble())
        dim?.let { put("dim", it.toDouble()) }
        if (frames.isNotEmpty()) put("frames", JSONObject().apply { frames.forEach { (k, v) -> put(k.name, v.toJson()) } })
    }

    companion object {
        fun fromJson(o: JSONObject?): Look {
            if (o == null) return Look()
            fun f(key: String, def: Float) = o.optDouble(key, def.toDouble()).toFloat()
            val frames = o.optJSONObject("frames")?.let { fo ->
                fo.keys().asSequence().mapNotNull { k -> runCatching { Shape.valueOf(k) to Frame.fromJson(fo.getJSONObject(k)) }.getOrNull() }.toMap()
            }.orEmpty()
            return Look(
                effect = runCatching { Effect.valueOf(o.optString("fx", "NONE")) }.getOrDefault(Effect.NONE),
                amount = f("amt", 1f),
                brightness = f("br", 0f),
                contrast = f("ct", 1f),
                saturation = f("sat", 1f),
                warmth = f("warm", 0f),
                blur = f("blur", 0f),
                vignette = f("vig", 0f),
                grain = f("grain", 0f),
                scrim = f("scrim", 0f),
                dim = if (o.has("dim")) f("dim", 0f) else null,
                frames = frames,
            )
        }

        fun parse(json: String?): Look = runCatching { fromJson(json?.takeIf { it.isNotBlank() }?.let(::JSONObject)) }.getOrDefault(Look())
    }
}

/**
 * Colour maths for looks, as 4×5 matrices in Android's ColorMatrix layout (offsets in 0..255),
 * so the same numbers drive the GPU shader and Compose's ColorFilter for thumbnails.
 */
object ColourFx {
    private const val LR = 0.2126f
    private const val LG = 0.7152f
    private const val LB = 0.0722f

    fun identity() = floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)

    /** Applies [inner] first, then [outer]. */
    fun concat(outer: FloatArray, inner: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (r in 0..3) {
            for (c in 0..3) {
                var sum = 0f
                for (k in 0..3) sum += outer[r * 5 + k] * inner[k * 5 + c]
                out[r * 5 + c] = sum
            }
            var t = outer[r * 5 + 4]
            for (k in 0..3) t += outer[r * 5 + k] * inner[k * 5 + 4]
            out[r * 5 + 4] = t
        }
        return out
    }

    fun mix(a: FloatArray, b: FloatArray, t: Float) = FloatArray(20) { a[it] + (b[it] - a[it]) * t }

    fun saturation(s: Float): FloatArray {
        val i = 1f - s
        return floatArrayOf(
            LR * i + s, LG * i, LB * i, 0f, 0f,
            LR * i, LG * i + s, LB * i, 0f, 0f,
            LR * i, LG * i, LB * i + s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    fun contrast(c: Float): FloatArray {
        val t = 128f * (1f - c)
        return floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)
    }

    fun brightness(b: Float): FloatArray {
        val t = b * 255f
        return floatArrayOf(1f, 0f, 0f, 0f, t, 0f, 1f, 0f, 0f, t, 0f, 0f, 1f, 0f, t, 0f, 0f, 0f, 1f, 0f)
    }

    fun scale(r: Float, g: Float, b: Float) = floatArrayOf(r, 0f, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, 0f, b, 0f, 0f, 0f, 0f, 0f, 1f, 0f)

    /** Lifts the blacks and lowers the whites: a soft, matte look. */
    fun fade(f: Float): FloatArray {
        val k = 1f - f
        val o = f * 255f * 0.5f
        return floatArrayOf(k, 0f, 0f, 0f, o, 0f, k, 0f, 0f, o, 0f, 0f, k, 0f, o, 0f, 0f, 0f, 1f, 0f)
    }

    private val sepia = floatArrayOf(
        0.393f, 0.769f, 0.189f, 0f, 0f,
        0.349f, 0.686f, 0.168f, 0f, 0f,
        0.272f, 0.534f, 0.131f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    /** Maps brightness onto a gradient from [lo] (shadows) to [hi] (highlights), as 0..1 RGB. */
    fun duotone(lo: FloatArray, hi: FloatArray): FloatArray {
        fun row(l: Float, h: Float) = floatArrayOf((h - l) * LR, (h - l) * LG, (h - l) * LB, 0f, l * 255f)
        return row(lo[0], hi[0]) + row(lo[1], hi[1]) + row(lo[2], hi[2]) + floatArrayOf(0f, 0f, 0f, 1f, 0f)
    }

    /** Warmer (+) or cooler (-), by nudging red and blue apart. */
    fun warmth(w: Float) = scale(1f + 0.12f * w, 1f + 0.02f * w, 1f - 0.14f * w)

    fun effect(e: Effect, accent: Int): FloatArray = when (e) {
        Effect.NONE -> identity()
        Effect.VIVID -> concat(contrast(1.12f), saturation(1.55f))
        Effect.WARM -> concat(scale(1.1f, 1.02f, 0.86f), saturation(1.1f))
        Effect.COOL -> concat(scale(0.88f, 1f, 1.12f), saturation(0.95f))
        Effect.FADE -> concat(fade(0.18f), saturation(0.8f))
        Effect.MONO -> saturation(0f)
        Effect.NOIR -> concat(contrast(1.6f), saturation(0f))
        Effect.SEPIA -> sepia
        Effect.VINTAGE -> concat(concat(contrast(0.88f), brightness(0.04f)), concat(scale(1.06f, 1f, 0.9f), mix(identity(), sepia, 0.5f)))
        Effect.DUOTONE -> {
            val a = floatArrayOf(((accent shr 16) and 0xFF) / 255f, ((accent shr 8) and 0xFF) / 255f, (accent and 0xFF) / 255f)
            duotone(FloatArray(3) { a[it] * 0.15f }, FloatArray(3) { a[it] + (1f - a[it]) * 0.3f })
        }
        Effect.NIGHT -> concat(concat(brightness(-0.06f), scale(0.78f, 0.88f, 1.12f)), saturation(0.7f))
    }

    /** The look's whole colour change: effect (by its amount), then saturation, warmth, contrast, brightness. */
    fun matrix(look: Look, accent: Int): FloatArray {
        val fx = mix(identity(), effect(look.effect, accent), look.amount.coerceIn(0f, 1f))
        return concat(brightness(look.brightness), concat(contrast(look.contrast), concat(warmth(look.warmth), concat(saturation(look.saturation), fx))))
    }
}
