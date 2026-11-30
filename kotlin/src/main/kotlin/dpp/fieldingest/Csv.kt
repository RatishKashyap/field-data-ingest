package dpp.fieldingest

import java.io.BufferedReader

/**
 * Reads a simple CSV (comma-separated, no quoted fields) as maps keyed by the header row.
 * Each row is paired with its line number in the file, for error messages.
 */
fun readCsv(reader: BufferedReader): Sequence<Pair<Int, Map<String, String>>> {
    val lines = reader.lineSequence().iterator()
    if (!lines.hasNext()) return emptySequence()
    val header = lines.next().split(",").map { it.trim() }

    var lineNo = 1
    return lines.asSequence()
        .map { line -> ++lineNo to line }
        .filter { (_, line) -> line.isNotBlank() }
        .map { (no, line) -> no to header.zip(line.split(",")).toMap() }
}
