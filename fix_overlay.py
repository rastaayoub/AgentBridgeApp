# Read and fix OverlayManager.kt
with open("app/src/main/java/com/agent/bridge/OverlayManager.kt", "r") as f:
    content = f.read()

# Fix the draw function to use explicit types
old_draw = '''    fun draw(type: String, data: JsonObject) {
        when (type) {
            "circle" -> { 
                val x = data.get("x")?.asFloat ?: 0.0f
                val y = data.get("y")?.asFloat ?: 0.0f
                val radius = data.get("radius")?.asFloat ?: 50.0f
                val color = data.get("color")?.asInt ?: 0xFFFF0000
                val strokeWidth = data.get("stroke_width")?.asFloat ?: 4.0f
                val filled = data.get("filled")?.asBoolean ?: false
                val duration = data.get("duration")?.asLong ?: 0L
                elements.add(OverlayElement("circle", x, y, 0.0f, 0.0f, radius, color, strokeWidth, filled, duration = duration))
                if (duration > 0) handler.postDelayed({ elements.remove(elements.last()) }, duration)
                invalidate() 
            }
            "text" -> { 
                val text = data.get("text")?.asString ?: ""
                val x = data.get("x")?.asFloat ?: 0.0f
                val y = data.get("y")?.asFloat ?: 0.0f
                val color = data.get("color")?.asInt ?: 0xFFFFFFFF
                val size = data.get("size")?.asFloat ?: 24.0f
                val duration = data.get("duration")?.asLong ?: 0L
                val background = data.get("background")?.asInt ?: 0x00000000
                elements.add(OverlayElement("text", x, y, text = text, color = color, textSize = size, backgroundColor = background, duration = duration))
                if (duration > 0) handler.postDelayed({ elements.remove(elements.last()) }, duration)
                invalidate() 
            }
        }
    }'''

new_draw = '''    fun draw(type: String, data: JsonObject) {
        when (type) {
            "circle" -> { 
                val x: Float = data.get("x")?.asFloat ?: 0.0f
                val y: Float = data.get("y")?.asFloat ?: 0.0f
                val radius: Float = data.get("radius")?.asFloat ?: 50.0f
                val color: Int = data.get("color")?.asInt ?: 0xFFFF0000
                val strokeWidth: Float = data.get("stroke_width")?.asFloat ?: 4.0f
                val filled: Boolean = data.get("filled")?.asBoolean ?: false
                val duration: Long = data.get("duration")?.asLong ?: 0L
                elements.add(OverlayElement("circle", x, y, 0.0f, 0.0f, radius, color, strokeWidth, filled, duration = duration))
                if (duration > 0) handler.postDelayed({ elements.remove(elements.last()) }, duration)
                invalidate() 
            }
            "text" -> { 
                val textStr: String = data.get("text")?.asString ?: ""
                val x: Float = data.get("x")?.asFloat ?: 0.0f
                val y: Float = data.get("y")?.asFloat ?: 0.0f
                val color: Int = data.get("color")?.asInt ?: 0xFFFFFFFF
                val size: Float = data.get("size")?.asFloat ?: 24.0f
                val duration: Long = data.get("duration")?.asLong ?: 0L
                val background: Int = data.get("background")?.asInt ?: 0x00000000
                elements.add(OverlayElement("text", x, y, text = textStr, color = color, textSize = size, backgroundColor = background, duration = duration))
                if (duration > 0) handler.postDelayed({ elements.remove(elements.last()) }, duration)
                invalidate() 
            }
        }
    }'''

content = content.replace(old_draw, new_draw)

with open("app/src/main/java/com/agent/bridge/OverlayManager.kt", "w") as f:
    f.write(content)

print("OverlayManager.kt fixed!")
