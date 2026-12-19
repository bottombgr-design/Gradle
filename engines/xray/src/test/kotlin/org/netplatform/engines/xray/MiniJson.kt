package org.netplatform.engines.xray

/** A strict little JSON reader for tests: objects, arrays, strings, numbers, booleans, null. */
object MiniJson {
    fun parse(text: String): Any? {
        val r = Reader(text)
        val v = r.value()
        r.ws()
        check(r.i == text.length) { "trailing data at ${r.i}" }
        return v
    }

    @Suppress("UNCHECKED_CAST")
    fun obj(text: String) = parse(text) as Map<String, Any?>

    private class Reader(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i] in " \n\r\t") i++ }
        fun value(): Any? {
            ws()
            return when (val c = s[i]) {
                '{' -> { i++; val m = linkedMapOf<String, Any?>(); ws()
                    if (s[i] == '}') { i++; return m }
                    while (true) { ws(); val k = str(); ws(); expect(':'); check(k !in m) { "duplicate key" }; m[k] = value(); ws()
                        if (s[i] == ',') { i++; continue }; expect('}'); return m } ; @Suppress("UNREACHABLE_CODE") m }
                '[' -> { i++; val l = mutableListOf<Any?>(); ws()
                    if (s[i] == ']') { i++; return l }
                    while (true) { l += value(); ws(); if (s[i] == ',') { i++; continue }; expect(']'); return l }; @Suppress("UNREACHABLE_CODE") l }
                '"' -> str()
                't' -> { lit("true"); true }
                'f' -> { lit("false"); false }
                'n' -> { lit("null"); null }
                else -> { check(c == '-' || c.isDigit()) { "bad char at $i" }; val st = i; i++
                    while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++; s.substring(st, i).toDouble().let { if (it % 1 == 0.0) it.toLong() else it } }
            }
        }
        fun expect(c: Char) { check(s[i] == c) { "expected $c at $i" }; i++ }
        fun lit(w: String) { check(s.startsWith(w, i)); i += w.length }
        fun str(): String {
            expect('"'); val b = StringBuilder()
            while (true) {
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> when (val e = s[i++]) {
                        'n' -> b.append('\n'); 'r' -> b.append('\r'); 't' -> b.append('\t')
                        '"' -> b.append('"'); '\\' -> b.append('\\'); '/' -> b.append('/')
                        'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> error("bad escape $e")
                    }
                    else -> { check(c.code >= 0x20) { "raw control character" }; b.append(c) }
                }
            }
        }
    }
}
