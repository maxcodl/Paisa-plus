package com.paisaplus.compose.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.paisaplus.compose.R

/** A shop's or bank's mark: its vector drawable, drawn at [scale] of a tile filled with [tile]. */
data class Brand(@DrawableRes val icon: Int, val tile: Color, val scale: Float = 0.56f)

private fun brand(icon: Int, tile: Long, scale: Float = 0.56f) = Brand(icon, Color(tile), scale)
private const val WHITE = 0xFFFFFFFF

/** Name pattern → brand, most specific first. Marks are bundled (res/drawable/brand_*.xml): nothing is looked up online. */
private val BRANDS: List<Pair<Regex, Brand>> = listOf(
    """swiggy""" to brand(R.drawable.brand_swiggy, 0xFFFC8019),
    """zomato""" to brand(R.drawable.brand_zomato, 0xFFE23744),
    """zepto""" to brand(R.drawable.brand_zepto, 0xFF950EDB, 0.74f),
    """jiomart""" to brand(R.drawable.brand_jiomart, 0xFFE30513, 0.6f),
    """bigbasket""" to brand(R.drawable.brand_bigbasket, 0xFF84C225),
    """amazon""" to brand(R.drawable.brand_amazon, WHITE, 0.62f),
    """aliexpress""" to brand(R.drawable.brand_aliexpress, 0xFFFF4747),
    """ikea""" to brand(R.drawable.brand_ikea, 0xFF0058A3),
    """\boyo""" to brand(R.drawable.brand_oyo, 0xFFEE2E24),
    """\buber\b""" to brand(R.drawable.brand_uber, 0xFF000000),
    """indigo""" to brand(R.drawable.brand_indigo, 0xFF09009B),
    """air ?india""" to brand(R.drawable.brand_airindia, 0xFFDA0E29),
    """bookmyshow""" to brand(R.drawable.brand_bookmyshow, 0xFFC4242B),
    """netflix""" to brand(R.drawable.brand_netflix, 0xFFE50914),
    """spotify""" to brand(R.drawable.brand_spotify, 0xFF1DB954),
    """youtube""" to brand(R.drawable.brand_youtube, 0xFFFF0000),
    """google ?pay|\bgpay\b""" to brand(R.drawable.brand_googlepay, 0xFF4285F4),
    """google ?play""" to brand(R.drawable.brand_googleplay, 0xFF414141),
    """\bgoogle\b""" to brand(R.drawable.brand_google, 0xFF4285F4),
    """\bclaude\b""" to brand(R.drawable.brand_claude, 0xFFD97757),
    """anthropic""" to brand(R.drawable.brand_anthropic, 0xFF191919),
    """\bapple\b""" to brand(R.drawable.brand_apple, 0xFF000000),
    """airtel""" to brand(R.drawable.brand_airtel, 0xFFE40000),
    """\bjio\b""" to brand(R.drawable.brand_jio, 0xFF0A2885),
    """phonepe""" to brand(R.drawable.brand_phonepe, 0xFF5F259F),
    """paytm""" to brand(R.drawable.brand_paytm, 0xFF00BAF2, 0.7f),
    """\bkfc\b""" to brand(R.drawable.brand_kfc, 0xFFF40027),
    """mcdonald""" to brand(R.drawable.brand_mcdonalds, 0xFFDA291C),
    """starbucks""" to brand(R.drawable.brand_starbucks, 0xFF006241),
    """burger king""" to brand(R.drawable.brand_burgerking, 0xFFD62300),
    """\bicici\b""" to brand(R.drawable.brand_icici, WHITE, 0.64f),
    """\bsbi\b|state bank""" to brand(R.drawable.brand_sbi, WHITE, 0.6f),
    """\baxis\b""" to brand(R.drawable.brand_axisbank, 0xFF971A4D),
    """\bhdfc\b""" to brand(R.drawable.brand_hdfcbank, 0xFF004B8D),
).map { (pattern, b) -> Regex(pattern, RegexOption.IGNORE_CASE) to b }

/** The brand of a known shop or bank in [name], or null. */
fun brandOf(name: String): Brand? = BRANDS.firstOrNull { it.first.containsMatchIn(name) }?.second

/** A known shop's or bank's mark on its brand-coloured tile; anything else shows [fallback]. */
@Composable
fun MerchantLogo(name: String, size: Dp, fallback: @Composable () -> Unit) {
    val b = remember(name) { brandOf(name) } ?: return fallback()
    Box(Modifier.size(size).clip(MaterialTheme.shapes.large).background(b.tile), Alignment.Center) {
        Image(painterResource(b.icon), null, Modifier.size(size * b.scale))
    }
}
