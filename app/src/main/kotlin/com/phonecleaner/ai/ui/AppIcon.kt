package com.phonecleaner.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PIXELS = 112
// 80 icons of 112 by 112 take 4 MB. Older ones are drawn again when they are needed.
private val icons = LruCache<String, Bitmap>(80)

private fun load(ctx: Context, pkg: String): Bitmap? = icons.get(pkg) ?: runCatching {
    ctx.packageManager.getApplicationIcon(pkg).toBitmap(PIXELS, PIXELS)
}.getOrNull()?.also { icons.put(pkg, it) }

/** The app's own icon, so that one recognises it. Removed apps have none and get a box. */
@Composable
fun AppIcon(pkg: String, size: Dp = 40.dp) {
    val ctx = LocalContext.current.applicationContext
    val picture by produceState(icons.get(pkg), pkg) { if (value == null) value = withContext(Dispatchers.IO) { load(ctx, pkg) } }
    val p = picture
    if (p != null) Image(p.asImageBitmap(), null, Modifier.size(size).clip(RoundedCornerShape(size * .24f)))
    else Box(Modifier.size(size), Alignment.Center) { SymbolPlate(Symbol.APK, color = look.muted, size = size) }
}
