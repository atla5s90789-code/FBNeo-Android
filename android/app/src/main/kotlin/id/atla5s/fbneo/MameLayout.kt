package id.atla5s.fbneo

import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Reads the layout file (default.lay) of a MAME artwork pack and works out how to lay its pictures
 * around the game screen. Plain Kotlin so it can be unit tested.
 */
object MameLayout {
    data class Box(val x: Float, val y: Float, val w: Float, val h: Float) {
        val right get() = x + w
        val bottom get() = y + h
        fun intersects(o: Box) = x < o.right && o.x < right && y < o.bottom && o.y < bottom
        fun union(o: Box): Box {
            val l = minOf(x, o.x); val t = minOf(y, o.y)
            return Box(l, t, maxOf(right, o.right) - l, maxOf(bottom, o.bottom) - t)
        }
    }

    /** What an element looks like: a picture file or a flat colour (ARGB). */
    class Element(val file: String?, val color: Int?)

    class Item(val element: Element, val box: Box)

    class View(val name: String, val screen: Box?, val items: List<Item>)

    class Layout(val views: List<View>)

    /** What to paint: a canvas of [width] x [height] pixels, the pictures in order, and the screen opening. */
    class Plan(val width: Int, val height: Int, val items: List<Placed>, val screen: Box?)

    class Placed(val element: Element, val box: Box)

    private fun Element.number(name: String): Float? = getAttribute(name).toFloatOrNull()

    private fun bounds(e: Element): Box? {
        val b = e.getElementsByTagName("bounds").item(0) as? Element ?: return null
        val x = b.number("x"); val y = b.number("y"); val w = b.number("width"); val h = b.number("height")
        if (x != null && y != null && w != null && h != null) return Box(x, y, w, h)
        val l = b.number("left"); val t = b.number("top"); val r = b.number("right"); val btm = b.number("bottom")
        return if (l != null && t != null && r != null && btm != null) Box(l, t, r - l, btm - t) else null
    }

    private fun color(e: Element): Int? {
        val c = e.getElementsByTagName("color").item(0) as? Element ?: return null
        fun part(name: String) = ((c.number(name) ?: 1f).coerceIn(0f, 1f) * 255).toInt()
        return (part("alpha") shl 24) or (part("red") shl 16) or (part("green") shl 8) or part("blue")
    }

    fun parse(xml: String): Layout {
        val factory = DocumentBuilderFactory.newInstance()
        // layouts are untrusted files: no external entities
        try { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (e: Exception) { }
        val root = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray())).documentElement
        val elements = HashMap<String, Element>()
        val views = ArrayList<View>()
        val children = root.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i) as? Element ?: continue
            when (node.tagName) {
                "element" -> {
                    val image = node.getElementsByTagName("image").item(0) as? Element
                    val rect = node.getElementsByTagName("rect").item(0) as? Element
                    when {
                        image != null && image.getAttribute("file").isNotEmpty() ->
                            elements[node.getAttribute("name")] = Element(image.getAttribute("file"), null)
                        rect != null -> elements[node.getAttribute("name")] = Element(null, color(rect) ?: -1)
                    }
                }
                "view" -> {
                    var screen: Box? = null
                    val items = ArrayList<Item>()
                    val parts = node.childNodes
                    for (j in 0 until parts.length) {
                        val part = parts.item(j) as? Element ?: continue
                        if (part.tagName == "screen") {
                            if (screen == null) screen = bounds(part)
                            continue
                        }
                        val element = elements[part.getAttribute("element")] ?: continue  // digits, text ...
                        items += Item(element, bounds(part) ?: continue)
                    }
                    views += View(node.getAttribute("name"), screen, items)
                }
            }
        }
        return Layout(views)
    }

    /** The view with the game screen in it, preferring the one meant for upright play. */
    fun mainView(layout: Layout): View? {
        val withScreen = layout.views.filter { it.screen != null }
        return withScreen.firstOrNull { it.name.contains("upright", true) || it.name.contains("artwork", true) }
            ?: withScreen.firstOrNull()
    }

    /**
     * [wholeLayout] keeps everything (marquee above, control panel below): good for an upright phone.
     * Otherwise only the part around the screen is kept: good for a sideways phone.
     */
    fun plan(view: View, wholeLayout: Boolean, longestSide: Int = 2048): Plan? {
        val screen = view.screen ?: return null
        var area = screen
        val items: List<Item>
        if (wholeLayout) {
            view.items.forEach { area = area.union(it.box) }
            items = view.items
        } else {
            // the biggest picture that covers the screen is the frame
            val frame = view.items.filter { it.box.intersects(screen) }.maxByOrNull { it.box.w * it.box.h }?.box
            if (frame != null) area = area.union(frame)
            items = view.items.filter { it.box.intersects(area) }
        }
        if (area.w <= 0 || area.h <= 0) return null
        val scale = longestSide / maxOf(area.w, area.h)
        fun map(b: Box) = Box((b.x - area.x) * scale, (b.y - area.y) * scale, b.w * scale, b.h * scale)
        return Plan(Math.round(area.w * scale).coerceAtLeast(1), Math.round(area.h * scale).coerceAtLeast(1),
            items.map { Placed(it.element, map(it.box)) }, map(screen))
    }
}
