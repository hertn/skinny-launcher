package app.skinnylauncher

/** A QR code for one short web address (up to 53 characters: version 3, lowest error correction, fixed mask). True = dark. */
fun qr(text: String): Array<BooleanArray> {
    val bytes = text.toByteArray(); require(bytes.size <= 53) { "too long for this QR code" }
    val n = 29; val dark = Array(n) { BooleanArray(n) }; val fixed = Array(n) { BooleanArray(n) }
    fun set(x: Int, y: Int, on: Boolean) { if (x in 0 until n && y in 0 until n) { dark[y][x] = on; fixed[y][x] = true } }

    // corner squares, the small square, timing lines
    for ((cx, cy) in listOf(3 to 3, n - 4 to 3, 3 to n - 4)) for (dy in -4..4) for (dx in -4..4) { val d = maxOf(Math.abs(dx), Math.abs(dy)); set(cx + dx, cy + dy, d != 2 && d != 4) }
    for (dy in -2..2) for (dx in -2..2) set(22 + dx, 22 + dy, maxOf(Math.abs(dx), Math.abs(dy)) != 1)
    for (i in 8 until n - 8) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
    // which correction level and mask were used
    val kind = 1 shl 3; var rem = kind; repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
    val bits = ((kind shl 10) or rem) xor 0x5412; fun bit(i: Int) = bits ushr i and 1 == 1
    for (i in 0..5) set(8, i, bit(i)); set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8)); for (i in 9..14) set(14 - i, 8, bit(i))
    for (i in 0..7) set(n - 1 - i, 8, bit(i)); for (i in 8..14) set(8, n - 15 + i, bit(i)); set(8, n - 8, true)

    // the text: mode and length take 12 bits, so everything is shifted by half a byte
    val data = IntArray(70); data[0] = 0x40 or (bytes.size ushr 4); data[1] = bytes.size and 15 shl 4
    bytes.forEachIndexed { i, b -> val v = b.toInt() and 255; data[i + 1] = data[i + 1] or (v ushr 4); data[i + 2] = v and 15 shl 4 }
    for (i in bytes.size + 2 until 55) data[i] = if ((i - bytes.size) % 2 == 0) 0xEC else 0x11
    // error correction
    fun times(a: Int, b: Int): Int { var z = 0; for (i in 7 downTo 0) { z = (z shl 1) xor ((z ushr 7) * 0x11D); z = z xor ((b ushr i and 1) * a) }; return z }
    val gen = IntArray(15); gen[14] = 1; var root = 1
    repeat(15) { for (j in 0 until 15) { gen[j] = times(gen[j], root); if (j < 14) gen[j] = gen[j] xor gen[j + 1] }; root = times(root, 2) }
    val ec = IntArray(15)
    for (i in 0 until 55) { val f = data[i] xor ec[0]; ec.copyInto(ec, 0, 1); ec[14] = 0; for (j in 0 until 15) ec[j] = ec[j] xor times(gen[j], f) }
    ec.copyInto(data, 55)

    var k = 0; var right = n - 1
    while (right >= 1) {
        if (right == 6) right = 5
        for (v in 0 until n) for (j in 0..1) {
            val x = right - j; val y = if ((right + 1) and 2 == 0) n - 1 - v else v
            if (!fixed[y][x]) { val on = k < 560 && data[k ushr 3] ushr (7 - (k and 7)) and 1 == 1; k++; dark[y][x] = on xor ((x + y) % 2 == 0) }
        }
        right -= 2
    }
    return dark
}
