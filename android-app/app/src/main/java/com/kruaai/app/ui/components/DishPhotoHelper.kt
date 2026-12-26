package com.kruaai.app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kruaai.app.R
import com.kruaai.app.data.model.Recipe
import java.io.File

@SuppressLint("DiscouragedApi")
@DrawableRes
fun resolveDishDrawable(context: Context, photoKey: String): Int {
    if (photoKey.isNotBlank()) {
        val dynamicId = context.resources.getIdentifier(photoKey, "drawable", context.packageName)
        if (dynamicId != 0) return dynamicId
    }
    return when (photoKey) {
        "dish_thai_soup" -> R.drawable.dish_thai_soup
        "dish_thai_curry" -> R.drawable.dish_thai_curry
        "dish_thai_salad" -> R.drawable.dish_thai_salad
        "dish_thai_noodle" -> R.drawable.dish_thai_noodle
        "dish_japanese" -> R.drawable.dish_japanese
        "dish_korean" -> R.drawable.dish_korean
        "dish_western" -> R.drawable.dish_western
        else -> R.drawable.dish_thai_stirfry
    }
}

/**
 * Displays either the user's own real cooked dish photo / AI-fetched dish photo
 * or the exact 1-to-1 bundled dish photograph — 100% offline-ready!
 */
@Composable
fun DishHeroImage(
    recipe: Recipe,
    modifier: Modifier = Modifier,
    scrimBottom: Boolean = true
) {
    val context = LocalContext.current
    val customFile = recipe.customPhotoPath?.let { File(it) }?.takeIf { it.exists() }
    val drawableRes = remember(recipe.photoKey) { resolveDishDrawable(context, recipe.photoKey) }
    val model: Any = customFile ?: drawableRes

    Box(modifier = modifier) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(model)
                .crossfade(true)
                .build(),
            contentDescription = recipe.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        if (scrimBottom) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.45f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.72f)
                        )
                    )
            )
        }
    }
}

/**
 * Ingredient visual icon badge mapped to Thai kitchen ingredients for instant scanning.
 */
fun ingredientEmoji(name: String, fallbackEmoji: String): String {
    val n = name.lowercase()
    return when {
        n.contains("หมู") || n.contains("เบคอน") || n.contains("แฮม") || n.contains("กุนเชียง") -> "🥓"
        n.contains("ไก่") -> "🍗"
        n.contains("เนื้อ") -> "🥩"
        n.contains("กุ้ง") -> "🦐"
        n.contains("หมึก") -> "🦑"
        n.contains("ปลา") || n.contains("แซลมอน") || n.contains("ทูน่า") -> "🐟"
        n.contains("ไข่") -> "🥚"
        n.contains("เต้าหู้") -> "🧈"
        n.contains("นม") || n.contains("กะทิ") || n.contains("ครีม") -> "🥛"
        n.contains("เนย") || n.contains("ชีส") -> "🧀"
        n.contains("พริก") -> "🌶️"
        n.contains("กระเทียม") -> "🧄"
        n.contains("หอม") -> "🧅"
        n.contains("มะนาว") -> "🍋"
        n.contains("มะเขือเทศ") -> "🍅"
        n.contains("เห็ด") -> "🍄"
        n.contains("แครอท") -> "🥕"
        n.contains("มันฝรั่ง") -> "🥔"
        n.contains("บรอกโคลี") -> "🥦"
        n.contains("ข้าวโพด") -> "🌽"
        n.contains("แตงกวา") -> "🥒"
        n.contains("ถั่ว") || n.contains("เม็ดมะม่วง") -> "🥜"
        n.contains("ใบ") || n.contains("ผัก") || n.contains("คะน้า") || n.contains("กะหล่ำ") || n.contains("ตะไคร้") || n.contains("ข่า") -> "🌿"
        n.contains("ข้าว") -> "🍚"
        n.contains("เส้น") || n.contains("วุ้นเส้น") || n.contains("บะหมี่") -> "🍜"
        n.contains("ขนมปัง") || n.contains("แป้ง") -> "🍞"
        n.contains("น้ำตาล") || n.contains("เกลือ") -> "🧂"
        n.contains("น้ำปลา") || n.contains("ซอส") || n.contains("ซีอิ๊ว") || n.contains("โชยุ") || n.contains("น้ำมัน") -> "🫙"
        else -> fallbackEmoji
    }
}
