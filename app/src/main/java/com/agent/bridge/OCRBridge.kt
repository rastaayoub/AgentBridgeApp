package com.agent.bridge

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.gson.JsonObject

class OCRBridge(private val context: Context) {
    private val textRecognizer: TextRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    fun recognizeText(imagePath: String): JsonObject = JsonObject().apply { addProperty("success", false); addProperty("error", "Not implemented") }
    fun recognizeTextFromBitmap(bitmap: Bitmap): JsonObject = JsonObject().apply { addProperty("success", false); addProperty("error", "Not implemented") }
    fun close() { textRecognizer.close() }
}
