package com.drts.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

data class AppEntry(
    val comp: String,
    val pkg: String,
    val activity: String?,
    val label: String,
)

object AppsRepo {
    private val icons = LruCache<String, ImageBitmap>(200)
    private val banners = LruCache<String, ImageBitmap>(80)

    fun cached(comp: String): ImageBitmap? = icons.get(comp)

    fun cachedBanner(comp: String): ImageBitmap? = banners.get(comp)

    /** Имя пакета из сохранённой строки "pkg/activity". */
    fun pkgOf(comp: String): String? {
        val p = ComponentName.unflattenFromString(comp)?.packageName
        if (p != null) return p
        return comp.takeIf { it.isNotEmpty() && !it.contains('/') && it.contains('.') }
    }

    /**
     * Все приложения с иконкой в списке (LAUNCHER + LEANBACK_LAUNCHER), без себя.
     * Одна карточка на пакет: TV-вариант (LEANBACK_LAUNCHER) приоритетнее обычного,
     * иначе приложение с двумя фильтрами (например Night Player .MainActivity и
     * .MainActivityTv, AmneziaWG) попадает в сетку дважды.
     */
    fun all(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val self = ctx.packageName
        val out = LinkedHashMap<String, AppEntry>()
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(cat)
            val list: List<ResolveInfo> = try {
                pm.queryIntentActivities(intent, 0)
            } catch (_: Exception) {
                emptyList()
            }
            for (ri in list) {
                val ai = ri.activityInfo ?: continue
                if (ai.packageName == self) continue
                val comp = ComponentName(ai.packageName, ai.name).flattenToString()
                if (out.containsKey(ai.packageName)) continue
                val label = try {
                    ri.loadLabel(pm).toString()
                } catch (_: Exception) {
                    ai.packageName
                }
                out[ai.packageName] = AppEntry(comp, ai.packageName, ai.name, label.ifBlank { ai.packageName })
            }
        }
        return out.values.sortedBy { it.label.lowercase() }
    }

    fun icon(ctx: Context, e: AppEntry): ImageBitmap? {
        icons.get(e.comp)?.let { return it }
        val pm = ctx.packageManager
        val d = try {
            if (e.activity != null) pm.getActivityIcon(ComponentName(e.pkg, e.activity)) else pm.getApplicationIcon(e.pkg)
        } catch (_: Exception) {
            try {
                pm.getApplicationIcon(e.pkg)
            } catch (_: Exception) {
                null
            }
        } ?: return null
        val bmp: Bitmap? = try {
            d.toBitmap(144, 144)
        } catch (_: Exception) {
            null
        }
        val img = bmp?.asImageBitmap() ?: return null
        icons.put(e.comp, img)
        return img
    }

    /** ТВ-баннер приложения (android:banner) для карточки; null — баннера нет. */
    fun banner(ctx: Context, e: AppEntry): ImageBitmap? {
        banners.get(e.comp)?.let { return it }
        val pm = ctx.packageManager
        val d = try {
            val act = if (e.activity != null) pm.getActivityBanner(ComponentName(e.pkg, e.activity)) else null
            act ?: pm.getApplicationBanner(e.pkg)
        } catch (_: Exception) {
            null
        } ?: return null
        val bmp: Bitmap? = try {
            d.toBitmap(480, 270)
        } catch (_: Exception) {
            null
        }
        val img = bmp?.asImageBitmap() ?: return null
        banners.put(e.comp, img)
        return img
    }

    fun launch(ctx: Context, e: AppEntry): Boolean {
        val pm = ctx.packageManager
        val primary: Intent? = try {
            if (e.activity != null) Intent().setClassName(e.pkg, e.activity) else pm.getLaunchIntentForPackage(e.pkg)
        } catch (_: Exception) {
            null
        }
        val intent = primary ?: try {
            pm.getLaunchIntentForPackage(e.pkg)
        } catch (_: Exception) {
            null
        }
        if (intent == null) return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            ctx.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
