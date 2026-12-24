package com.phonecleaner.ai.files

/**
 * Finds pictures of the same subject by comparing a 64-bit fingerprint of each
 * (a 9x8 grey version, neighbouring pixels compared). Runs on the phone.
 */
object Similar {
    /** [grey] is 9 wide and 8 high, row by row. */
    fun fingerprint(grey: IntArray): Long {
        var h = 0L
        for (y in 0 until 8) for (x in 0 until 8) h = (h shl 1) or if (grey[y * 9 + x] > grey[y * 9 + x + 1]) 1L else 0L
        return h
    }

    fun distance(a: Long, b: Long) = java.lang.Long.bitCount(a xor b)

    /** Almost one colour: such pictures all get the same fingerprint and say nothing. */
    fun flat(grey: IntArray) = grey.max() - grey.min() < 16

    /**
     * Groups pictures taken within [windowMs] of each other that look alike. The
     * largest file comes first: it usually has the most detail.
     */
    fun group(pictures: List<Pair<FileItem, Long>>, windowMs: Long = 3 * 60_000L, near: Int = 10): List<List<FileItem>> {
        val groups = ArrayList<MutableList<Pair<FileItem, Long>>>()
        val byFolder = pictures.groupBy { it.first.path.substringBeforeLast('/') }
        for (folder in byFolder.values) {
            var current: MutableList<Pair<FileItem, Long>>? = null
            for (p in folder.sortedBy { it.first.modified }) {
                val last = current?.last()
                // Compared with the first as well, so a slow pan does not glue unlike pictures together.
                if (last != null && p.first.modified - last.first.modified <= windowMs && distance(p.second, last.second) <= near && distance(p.second, current!!.first().second) <= near + 4) {
                    current.add(p)
                } else {
                    current = mutableListOf(p)
                    groups += current
                }
            }
        }
        return groups.filter { it.size > 1 }.map { g -> g.map { it.first }.sortedByDescending { it.size } }.sortedByDescending { g -> g.drop(1).sumOf { it.size } }
    }
}
