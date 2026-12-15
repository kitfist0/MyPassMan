package my.passman.favicon

/** What a service icon goes on, judged by the icon's own pixels. */
sealed interface IconBackdrop {
    /**
     * The icon brings its own background (a filled square, or one with rounded corners): it fills
     * the whole tile, and [argb] (its background's color) fills in where its corners are clear.
     */
    data class Own(
        val argb: Int,
    ) : IconBackdrop

    /** A mark on transparency: it needs a light backdrop of ours, and room around it. */
    data object Light : IconBackdrop

    companion object {
        /**
         * Looks at the middle of each edge of the [width] x [height] image in [pixels] (ARGB, row
         * by row): if nearly all of it is opaque, the icon has its own background. Corners are
         * left out, since an icon with its own background often rounds them off, and so is the
         * outermost pixel, which is often blended or left clear.
         */
        fun of(
            width: Int,
            height: Int,
            pixels: IntArray,
        ): IconBackdrop {
            require(pixels.size == width * height) { "Expected ${width * height} pixels, got ${pixels.size}" }
            if (width < MIN_SIZE || height < MIN_SIZE) return Light
            val samples = edgeSamples(width, height).map { (x, y) -> pixels[y * width + x] }
            val opaque = samples.filter { alpha(it) >= OPAQUE_ALPHA }
            if (opaque.size < samples.size * OWN_BACKGROUND_SHARE) return Light
            return Own(averageColor(opaque))
        }

        private fun edgeSamples(
            width: Int,
            height: Int,
        ): List<Pair<Int, Int>> {
            val inset = 1
            val xs = middle(width)
            val ys = middle(height)
            return xs.map { it to inset } +
                xs.map { it to height - 1 - inset } +
                ys.map { inset to it } +
                ys.map { width - 1 - inset to it }
        }

        /** The middle half of an edge [length] pixels long: clear of rounded corners. */
        private fun middle(length: Int): IntRange = length / 4..length - 1 - length / 4

        private fun averageColor(colors: List<Int>): Int {
            fun average(channel: (Int) -> Int) = colors.sumOf(channel) / colors.size
            return (0xFF shl 24) or
                (average { it shr 16 and 0xFF } shl 16) or
                (average { it shr 8 and 0xFF } shl 8) or
                average { it and 0xFF }
        }

        private fun alpha(argb: Int): Int = argb ushr 24

        private const val MIN_SIZE = 8
        private const val OPAQUE_ALPHA = 0xF0

        /** Share of the edge that must be opaque: allows for a little anti-aliasing or a notch. */
        private const val OWN_BACKGROUND_SHARE = 0.9
    }
}
