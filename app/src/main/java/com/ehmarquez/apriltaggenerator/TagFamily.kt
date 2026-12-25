package com.ehmarquez.apriltaggenerator

/**
 * A tag family that can render any of its ids as a grid of cells.
 * `true` = white cell, `false` = black cell. The grid includes a white
 * quiet zone around the marker.
 */
interface TagFamily {
    val displayName: String
    val count: Int

    /** Square grid of cells for [id], row-major: grid[row][col]. */
    fun grid(id: Int): Array<BooleanArray>
}

class AprilTagFamily(
    override val displayName: String,
    private val codes: LongArray,
    private val nbits: Int,
    private val widthAtBorder: Int,
    private val totalWidth: Int,
    private val bitX: IntArray,
    private val bitY: IntArray,
) : TagFamily {
    override val count: Int get() = codes.size

    override fun grid(id: Int): Array<BooleanArray> {
        require(id in codes.indices)
        // Mirrors apriltag_to_image(): black canvas, white outer ring,
        // white data cells where the code bit is set.
        val g = Array(totalWidth) { BooleanArray(totalWidth) }
        for (i in 0 until totalWidth) {
            g[0][i] = true
            g[totalWidth - 1][i] = true
            g[i][0] = true
            g[i][totalWidth - 1] = true
        }
        val borderStart = (totalWidth - widthAtBorder) / 2
        val code = codes[id]
        for (i in 0 until nbits) {
            if (code and (1L shl (nbits - i - 1)) != 0L) {
                g[bitY[i] + borderStart][bitX[i] + borderStart] = true
            }
        }
        return g
    }
}

class ArucoFamily(
    override val displayName: String,
    private val markerSize: Int,
    private val bytesPerMarker: Int,
    private val bytes: IntArray,
) : TagFamily {
    override val count: Int get() = bytes.size / bytesPerMarker

    override fun grid(id: Int): Array<BooleanArray> {
        require(id in 0 until count)
        // 1-cell white quiet zone + 1-cell black border + inner bits,
        // matching OpenCV generateImageMarker(borderBits = 1) plus quiet zone.
        val size = markerSize + 4
        val g = Array(size) { BooleanArray(size) { true } }
        for (r in 1 until size - 1) {
            for (c in 1 until size - 1) g[r][c] = false
        }
        val totalBits = markerSize * markerSize
        val base = id * bytesPerMarker
        for (bit in 0 until totalBits) {
            val byteIndex = bit / 8
            val bitInByte = bit % 8
            val value: Int = if (byteIndex < totalBits / 8) {
                // Full bytes: most-significant bit first.
                (bytes[base + byteIndex] shr (7 - bitInByte)) and 1
            } else {
                // Final partial byte: remaining bits live in the low
                // positions (see ArucoData doc).
                val remaining = totalBits % 8
                (bytes[base + byteIndex] shr (remaining - 1 - bitInByte)) and 1
            }
            if (value == 1) {
                g[2 + bit / markerSize][2 + bit % markerSize] = true
            }
        }
        return g
    }
}

object TagFamilies {
    val all: List<TagFamily> = listOf(
        AprilTagFamily(
            "AprilTag 36h11", AprilTagData.TAG36H11_CODES, AprilTagData.TAG36H11_NBITS,
            AprilTagData.TAG36H11_WIDTH_AT_BORDER, AprilTagData.TAG36H11_TOTAL_WIDTH,
            AprilTagData.TAG36H11_BIT_X, AprilTagData.TAG36H11_BIT_Y,
        ),
        AprilTagFamily(
            "AprilTag 25h9", AprilTagData.TAG25H9_CODES, AprilTagData.TAG25H9_NBITS,
            AprilTagData.TAG25H9_WIDTH_AT_BORDER, AprilTagData.TAG25H9_TOTAL_WIDTH,
            AprilTagData.TAG25H9_BIT_X, AprilTagData.TAG25H9_BIT_Y,
        ),
        AprilTagFamily(
            "AprilTag 16h5", AprilTagData.TAG16H5_CODES, AprilTagData.TAG16H5_NBITS,
            AprilTagData.TAG16H5_WIDTH_AT_BORDER, AprilTagData.TAG16H5_TOTAL_WIDTH,
            AprilTagData.TAG16H5_BIT_X, AprilTagData.TAG16H5_BIT_Y,
        ),
        ArucoFamily(
            "ArUco 4x4_50", ArucoData.DICT_4X4_50_MARKER_SIZE,
            ArucoData.DICT_4X4_50_BYTES_PER_MARKER, ArucoData.DICT_4X4_50_BYTES,
        ),
        ArucoFamily(
            "ArUco 5x5_100", ArucoData.DICT_5X5_100_MARKER_SIZE,
            ArucoData.DICT_5X5_100_BYTES_PER_MARKER, ArucoData.DICT_5X5_100_BYTES,
        ),
        ArucoFamily(
            "ArUco 6x6_250", ArucoData.DICT_6X6_250_MARKER_SIZE,
            ArucoData.DICT_6X6_250_BYTES_PER_MARKER, ArucoData.DICT_6X6_250_BYTES,
        ),
        ArucoFamily(
            "ArUco 7x7_1000", ArucoData.DICT_7X7_1000_MARKER_SIZE,
            ArucoData.DICT_7X7_1000_BYTES_PER_MARKER, ArucoData.DICT_7X7_1000_BYTES,
        ),
    )
}
