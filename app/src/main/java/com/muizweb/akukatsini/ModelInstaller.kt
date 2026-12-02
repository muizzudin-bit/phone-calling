package com.muizweb.akukatsini

import android.content.Context
import android.content.res.AssetManager
import java.io.File

/** Salin model Vosk dari assets ke storage dalaman (sekali sahaja setiap versi app). */
object ModelInstaller {
    fun ensure(c: Context): File {
        val target = File(c.filesDir, "model")
        val marker = File(c.filesDir, "model.siap")
        val ver = try {
            @Suppress("DEPRECATION")
            c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime.toString()
        } catch (e: Exception) {
            "1"
        }
        if (target.isDirectory && marker.exists() && marker.readText() == ver) return target

        val top = c.assets.list("model")
        if (top == null || top.isEmpty()) {
            throw IllegalStateException("Model suara tak ada dalam app (assets/model)")
        }
        target.deleteRecursively()
        copy(c.assets, "model", target)
        marker.writeText(ver)
        return target
    }

    private fun copy(am: AssetManager, path: String, dest: File) {
        val children = am.list(path) ?: emptyArray()
        if (children.isEmpty()) {
            dest.parentFile?.mkdirs()
            am.open(path).use { input -> dest.outputStream().use { out -> input.copyTo(out) } }
        } else {
            dest.mkdirs()
            for (name in children) copy(am, "$path/$name", File(dest, name))
        }
    }
}
