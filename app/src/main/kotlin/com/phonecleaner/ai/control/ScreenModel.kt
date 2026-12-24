package com.phonecleaner.ai.control

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
    val empty get() = right <= left || bottom <= top
    fun contains(x: Int, y: Int) = x in left until right && y in top until bottom
    val area get() = (right - left).toLong() * (bottom - top)
}

/** One node of the raw accessibility tree, without any Android types so it can be tested. */
data class RawNode(
    val text: String? = null,
    val desc: String? = null,
    val cls: String = "",
    val viewId: String? = null,
    val box: Box = Box(0, 0, 0, 0),
    val clickable: Boolean = false,
    val longClickable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val password: Boolean = false,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    /** The app this node belongs to. Widgets and notifications differ from the window they sit in. */
    val pkg: String? = null,
    val hint: String? = null,
    val children: List<RawNode> = emptyList(),
    /** The live AccessibilityNodeInfo; opaque here. */
    val handle: Any? = null,
)

/** [shade] is the notification shade or another system panel, which shows other apps' content. */
data class RawWindow(val pkg: String, val title: String?, val root: RawNode, val shade: Boolean = false)

data class UiElement(
    val id: Int,
    val pkg: String,
    val role: String,
    val label: String,
    val box: Box,
    val interactive: Boolean,
    val checked: Boolean? = null,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val password: Boolean = false,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val handle: Any? = null,
)

data class ScreenState(
    val pkg: String,
    val title: String?,
    val elements: List<UiElement>,
    val width: Int = 0,
    val height: Int = 0,
    val locked: Boolean = false,
    /** Part of the screen belongs to a private app and was left out. */
    val partlyHidden: Boolean = false,
) {
    fun element(id: Int) = elements.firstOrNull { it.id == id }

    /** The smallest interactive element at a point, or the smallest element of any kind. */
    fun at(x: Int, y: Int): UiElement? {
        val hits = elements.filter { it.box.contains(x, y) && !it.scrollable }
        return hits.filter { it.interactive }.minByOrNull { it.box.area } ?: hits.minByOrNull { it.box.area }
    }

    /** What Claude reads. Compact: one line per element. */
    fun describe(): String = buildString {
        append("App: ").append(pkg)
        if (!title.isNullOrBlank()) append("  Window: ").append(title)
        append("  Size: ").append(width).append('x').append(height).append('\n')
        if (elements.isEmpty()) append("(no readable elements; ask for a screenshot)")
        for (e in elements) append(line(e)).append('\n')
    }.trimEnd()

    /**
     * The lines that differ from [old] when this is still the same page with the
     * same numbering, else null (then the whole list is needed).
     */
    fun changesSince(old: ScreenState?): String? {
        if (old == null || old.pkg != pkg || old.title != title || old.elements.size != elements.size || elements.size < 6) return null
        val changed = elements.indices.filter { line(elements[it]) != line(old.elements[it]) }
        return if (changed.size > elements.size / 4) null else changed.joinToString("\n") { line(elements[it]) }
    }

    private fun line(e: UiElement): String = buildString {
            append('[').append(e.id).append("] ").append(e.role)
            if (e.label.isNotEmpty()) append(" \"").append(e.label.replace('"', '\'')).append('"')
            e.checked?.let { append(if (it) " ON" else " OFF") }
            if (e.selected) append(" selected")
            if (!e.enabled) append(" disabled")
            append(" @").append(e.box.centerX).append(',').append(e.box.centerY)
    }

    /** Changes whenever something the user would notice changes. */
    fun fingerprint(): Int = elements.map { listOf(it.role, it.label, it.checked, it.box) }.hashCode() * 31 + pkg.hashCode()
}

object ScreenReader {
    private const val MAX_ELEMENTS = 160
    private const val MAX_LABEL = 160

    fun read(windows: List<RawWindow>, width: Int, height: Int, locked: Boolean = false): ScreenState {
        val out = ArrayList<UiElement>()
        var dropped = false
        for (w in windows) {
            if (w.shade || Guard.hidden(w.pkg) || Guard.secretPage(w.title)) {
                dropped = true
                continue
            }
            val visible = prune(w.root) { dropped = true }
            if (visible != null) walk(visible, emptyList(), w.pkg, width, height, out)
        }
        val main = windows.firstOrNull()
        val pkg = when {
            main == null -> ""
            main.shade || Guard.secretPage(main.title) -> Guard.HIDDEN_PAGE
            else -> main.pkg
        }
        return ScreenState(pkg, if (Guard.hidden(pkg)) null else main?.title, out.take(MAX_ELEMENTS), width, height, locked, dropped)
    }

    /** Removes everything that belongs to a private app, such as its widget on the home screen. */
    private fun prune(n: RawNode, onDrop: () -> Unit): RawNode? {
        if (n.pkg != null && Guard.isPrivate(n.pkg)) {
            onDrop()
            return null
        }
        return if (n.children.isEmpty()) n else n.copy(children = n.children.mapNotNull { prune(it, onDrop) })
    }

    private val secretField = Regex(
        "lösenord|password|passwd|passcode|(^|[^a-zåäö])(pin|otp|cvc|cvv|kod|code|kortnummer|personnummer)([^a-zåäö]|$)|card.?number|engångskod|verifieringskod|verification",
        RegexOption.IGNORE_CASE,
    )

    /** Password fields, and fields for codes and card numbers that do not say so themselves. */
    private fun secret(n: RawNode) = n.password ||
        (n.editable && listOfNotNull(n.hint, n.desc, n.viewId?.substringAfterLast('/')).any { secretField.containsMatchIn(it.replace('_', ' ')) })

    private fun clean(s: CharSequence?): String =
        s?.toString()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()

    /** Never exposes what is typed in a password field. */
    private fun own(n: RawNode): String {
        if (secret(n)) return clean(n.desc ?: n.hint)
        val t = clean(n.text)
        val d = clean(n.desc)
        return when {
            t.isEmpty() -> d
            d.isEmpty() || d == t -> t
            else -> "$t · $d"
        }
    }

    private fun interactive(n: RawNode) = n.clickable || n.longClickable || n.editable

    /** Text of non-interactive descendants: the label a person would read on a row. */
    private fun gather(n: RawNode, into: MutableList<String>) {
        for (c in n.children) {
            if (interactive(c)) continue
            own(c).takeIf { it.isNotEmpty() && it !in into }?.let { into += it }
            gather(c, into)
        }
    }

    /** A switch or checkbox that belongs to the row but is not clickable by itself. */
    private fun toggleIn(n: RawNode): RawNode? {
        for (c in n.children) {
            if (interactive(c)) continue
            if (c.checkable) return c
            toggleIn(c)?.let { return it }
        }
        return null
    }

    private fun role(n: RawNode, toggle: RawNode?): String {
        val cls = (toggle ?: n).cls.substringAfterLast('.')
        return when {
            secret(n) -> "password-field"
            n.editable -> "text-field"
            n.checkable || toggle != null -> when {
                cls.contains("Radio") -> "radio"
                cls.contains("CheckBox") || cls.contains("CheckedText") -> "checkbox"
                else -> "switch"
            }
            cls.contains("Button") -> "button"
            interactive(n) -> "item"
            cls.contains("Image") -> "image"
            else -> "text"
        }
    }

    private fun walk(n: RawNode, above: List<RawNode>, pkg: String, width: Int, height: Int, out: MutableList<UiElement>) {
        if (out.size >= MAX_ELEMENTS) return
        val visible = !n.box.empty && n.box.right > 0 && n.box.bottom > 0 && n.box.left < width && n.box.top < height
        val touch = interactive(n)
        var consumed = false
        if (visible && touch) {
            val toggle = if (n.checkable) n else toggleIn(n)
            val parts = ArrayList<String>()
            own(n).takeIf { it.isNotEmpty() }?.let { parts += it }
            if (!secret(n)) gather(n, parts)
            val label = parts.joinToString(" · ").ifEmpty { if (secret(n)) "" else around(n, above) }
            out += element(n, pkg, role(n, toggle), label, true, toggle?.checked, out.size)
            consumed = true
        } else if (visible && n.scrollable) {
            out += element(n, pkg, "scroll-area", own(n), false, null, out.size)
        } else if (visible && (own(n).isNotEmpty() || n.checkable)) {
            out += element(n, pkg, role(n, null), own(n), n.checkable, if (n.checkable) n.checked else null, out.size)
        }
        val path = above + n
        for (c in n.children) if (consumed) walkInteractive(c, path, pkg, width, height, out) else walk(c, path, pkg, width, height, out)
    }

    /** Inside a row whose text is already reported: only separately clickable parts are listed. */
    private fun walkInteractive(n: RawNode, above: List<RawNode>, pkg: String, width: Int, height: Int, out: MutableList<UiElement>) {
        if (interactive(n)) walk(n, above, pkg, width, height, out)
        else for (c in n.children) walkInteractive(c, above + n, pkg, width, height, out)
    }

    /**
     * A switch or icon without text of its own belongs to the row it sits in. Both
     * Claude and the safety rules must judge it by that row's text.
     */
    private fun around(n: RawNode, above: List<RawNode>): String {
        val limit = maxOf((n.box.bottom - n.box.top) * 4, 1)
        for (p in above.asReversed()) {
            if (p.box.bottom - p.box.top > limit) return ""
            val texts = ArrayList<String>()
            fun all(x: RawNode) {
                if (x === n) return
                own(x).takeIf { it.isNotEmpty() && it !in texts }?.let { texts += it }
                x.children.forEach { all(it) }
            }
            all(p)
            if (texts.isNotEmpty()) return texts.joinToString(", ")
        }
        return ""
    }

    private fun element(n: RawNode, pkg: String, role: String, label: String, interactive: Boolean, checked: Boolean?, index: Int) =
        UiElement(
            id = index + 1, pkg = n.pkg ?: pkg, role = role,
            label = if (label.length > MAX_LABEL) label.take(MAX_LABEL) + "…" else label,
            box = n.box, interactive = interactive, checked = checked, editable = n.editable, scrollable = n.scrollable,
            password = secret(n), enabled = n.enabled, selected = n.selected, handle = n.handle,
        )
}

/** Recognises the system's "Pair device with pairing code" box and the Wireless debugging page. */
object PairingDialog {
    data class Found(val code: String?, val port: Int?)

    private val codeRe = Regex("^\\D{0,40}?(\\d{3})\\s?(\\d{3})\\D{0,3}$")
    private val addressRe = Regex("(?:\\d{1,3}(?:\\.\\d{1,3}){3}|\\[[0-9a-fA-F:.%a-z]+])\\s?:\\s?(\\d{4,5})(?!\\d)")

    fun parse(texts: List<String>): Found {
        val port = texts.firstNotNullOfOrNull { addressRe.find(it)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { p -> p in 1024..65535 } }
        val code = texts.filterNot { addressRe.containsMatchIn(it) }
            .firstNotNullOfOrNull { codeRe.matchEntire(it.trim())?.let { m -> m.groupValues[1] + m.groupValues[2] } }
        return Found(code, port)
    }
}
