package com.arborealbio.leads

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.IOException

private const val MAX_SIDE = 2000

/** Card photo handling and on-device text reading. */
object CardReader {
    /** Turns the photo upright and shrinks it, so thousands of cards fit on a phone. */
    fun shrink(source: File, target: File) {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, size)
        var sample = 1
        while (maxOf(size.outWidth, size.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val raw = BitmapFactory.decodeFile(source.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("Photo could not be opened")
        val degrees = when (ExifInterface(source.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(raw.width, raw.height))
        val matrix = Matrix().apply { postScale(scale, scale); postRotate(degrees) }
        val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        val temp = File(target.path + ".tmp")
        temp.outputStream().use {
            if (!out.compress(Bitmap.CompressFormat.JPEG, 80, it)) throw IOException("Photo could not be saved")
        }
        if (!temp.renameTo(target)) throw IOException("Photo could not be saved")
    }

    /** Reads the saved photo. Both callbacks run on the main thread. */
    fun read(photo: File, hindi: Boolean, done: (List<CardLine>) -> Unit, failed: (Exception) -> Unit) {
        val bitmap = BitmapFactory.decodeFile(photo.path)
        if (bitmap == null) { failed(IOException("Photo could not be opened")); return }
        val reader = if (hindi) {
            TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
        } else {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }
        reader.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                done(result.textBlocks.flatMap { it.lines }
                    .map { CardLine(it.text, it.boundingBox?.height() ?: 0) })
            }
            .addOnFailureListener { failed(it) }
            .addOnCompleteListener { reader.close() }
    }
}
