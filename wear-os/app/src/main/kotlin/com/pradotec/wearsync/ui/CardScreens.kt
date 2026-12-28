package com.pradotec.wearsync.ui

import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.google.zxing.common.BitMatrix
import com.pradotec.wearsync.CardCode
import com.pradotec.wearsync.R
import com.pradotec.wearsync.WatchCheck
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.protocol.Card
import kotlin.math.floor

/** Parts of the screen that stay clear of its round edge. */
private const val WIDE = 0.84f
private const val SQUARE = 0.6f

/** Paying belongs to the watch's own wallet app: WearSync only opens it. */
@Composable
internal fun CardsScreen(state: WatchState, open: (Int) -> Unit) {
    val context = LocalContext.current
    val wallet = remember { context.packageManager.getLaunchIntentForPackage(WatchCheck.GOOGLE_WALLET) }
    val nfc = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION) }
    ListScreen(R.string.cards_short) {
        state.cards.forEachIndexed { index, card -> action({ card.name.ifBlank { card.value } }, icon = R.drawable.ic_card) { open(index) } }
        if (state.cards.isEmpty()) empty(R.drawable.ic_card, null, R.string.no_cards)
        when {
            wallet != null -> action(R.string.pay, detail = { "Google Wallet" }) { context.startActivity(wallet) }
            nfc -> note(R.string.wallet_missing)
            else -> note(R.string.no_nfc)
        }
    }
}

/** Bright and white, as scanners need, and it does not go to sleep. */
@Composable
internal fun CardScreen(card: Card?) {
    if (card == null) return ListScreen(R.string.cards) { note(R.string.no_cards) }
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window?.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window?.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }
    }
    val screen = LocalConfiguration.current.screenWidthDp
    val pixels = with(LocalDensity.current) { (screen * if (CardCode.isWide(card.format)) WIDE else SQUARE).dp.toPx() }
    // A module narrower than a pixel cannot be drawn.
    val whole = remember(card) { CardCode.modules(card) }
    val modules = whole?.takeIf { it.width <= pixels }
    Column(Modifier.fillMaxSize().background(Color.White), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Text(card.name, Modifier.fillMaxWidth(0.6f), color = Color.Black, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
        when {
            whole != null && modules == null -> Text(stringResource(R.string.code_too_long), Modifier.fillMaxWidth(0.8f), color = Color.Black, textAlign = TextAlign.Center)
            modules == null -> Text(card.value, Modifier.fillMaxWidth(0.8f), color = Color.Black, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
            CardCode.isWide(card.format) -> Code(modules, card.name, Modifier.fillMaxWidth(WIDE).height((screen * 0.32f).dp))
            else -> Code(modules, card.name, Modifier.size((screen * SQUARE).dp))
        }
        if (modules != null && CardCode.isWide(card.format)) {
            Text(card.value, Modifier.fillMaxWidth(0.7f), color = Color.Black, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Whole pixels for each module, or lines would get uneven widths. */
@Composable
private fun Code(modules: BitMatrix, name: String, modifier: Modifier) = Canvas(modifier.semantics { contentDescription = name }) {
    val across = floor(size.width / modules.width).coerceAtLeast(1f)
    // A code made of lines is one module high, and is stretched.
    val down = if (modules.height == 1) size.height else floor(size.height / modules.height).coerceAtLeast(1f).coerceAtMost(across * 3)
    val left = floor((size.width - across * modules.width) / 2)
    val top = floor((size.height - down * modules.height) / 2)
    for (y in 0 until modules.height) {
        for (x in 0 until modules.width) {
            if (modules.get(x, y)) drawRect(Color.Black, Offset(left + x * across, top + y * down), Size(across, down))
        }
    }
}
