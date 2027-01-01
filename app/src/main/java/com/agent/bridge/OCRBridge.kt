package com.agent.bridge

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.gson.JsonObject

class OCRBridge(private val context: Context) {

    private val textRecognizer: TextRecognizer = TextRecognition.getClient(TextRecognition.getDefaultOptions())

    fun recognizeText(imagePath: String): JsonObject {
        val result = JsonObject()
        result.addProperty("success", false)
        result.addProperty("error", "Not fully implemented")
        return result
    }
    
    fun recognizeTextFromBitmap(bitmap: Bitmap): JsonObject {
        val result = JsonObject()
        result.addProperty("success", false)
        result.addProperty("error", "Not fully implemented")
        return result
    }
    
    fun close() {
        textRecognizer.close()
    }
}
