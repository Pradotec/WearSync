package com.pradotec.wearsync.ui

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import kotlinx.coroutines.delay
import com.pradotec.wearsync.WatchState
import com.pradotec.wearsync.WatchCore
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.produceState
import androidx.compose.runtime.State
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.pradotec.wearsync.Coach
import com.pradotec.wearsync.R

// What every screen is made of.

internal val Orange = Color(0xFFFF9F43)
internal val Green = Color(0xFF3DDC97)
internal val Quiet = Color(0xFF6E7F96)

/** Black saves the battery, and one electric blue leads to what matters: only one button of a screen is filled with it. */
@Composable
fun WearSyncTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = ColorScheme(
        primary = Color(0xFF1E90FF),
        primaryDim = Color(0xFF5CB3FF),
        onPrimary = Color(0xFF00111F),
        primaryContainer = Color(0xFF0B3A66),
        onPrimaryContainer = Color(0xFFD5EAFF),
        secondary = Color(0xFFA9B4C6),
        onSecondary = Color(0xFF0B0F16),
        secondaryContainer = Color(0xFF1C2533),
        onSecondaryContainer = Color(0xFFE6EDF7),
        tertiary = Green,
        onTertiary = Color(0xFF00210F),
        surfaceContainerLow = Color(0xFF0E131B),
        surfaceContainer = Color(0xFF141A24),
        surfaceContainerHigh = Color(0xFF1C2533),
        onSurface = Color(0xFFE6EDF7),
        onSurfaceVariant = Color(0xFFA9B4C6),
        outline = Quiet,
        outlineVariant = Color(0xFF2A3547),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF3A1416),
        errorContainer = Color(0xFF3A1416),
        onErrorContainer = Color(0xFFFFB4AB),
        background = Color.Black,
        onBackground = Color(0xFFE6EDF7),
    ),
    content = content,
)

private val LocalSpec = compositionLocalOf<TransformationSpec?> { null }

@Composable
internal fun ListScreen(@StringRes title: Int, content: TransformingLazyColumnScope.() -> Unit) = ListScreen(stringResource(title), content)

/** A list that shrinks and fades towards the round edge, instead of being cut by it. */
@Composable
internal fun ListScreen(title: String?, content: TransformingLazyColumnScope.() -> Unit) {
    val list = rememberTransformingLazyColumnState()
    CompositionLocalProvider(LocalSpec provides rememberTransformationSpec()) {
        ScreenScaffold(scrollState = list) { padding ->
            TransformingLazyColumn(state = list, contentPadding = padding) {
                title?.let { header(it) }
                content()
            }
        }
    }
}

/** For the surfaces of a list: `Button`, `Card`, `SwitchButton`. */
@Composable
internal fun TransformingLazyColumnItemScope.edge(): SurfaceTransformation = SurfaceTransformation(LocalSpec.current ?: rememberTransformationSpec())

@Composable
internal fun TransformingLazyColumnItemScope.full(): Modifier = Modifier.fillMaxWidth().transformedHeight(this, LocalSpec.current ?: rememberTransformationSpec())

/** For what has no surface of its own, such as a text. */
@Composable
internal fun TransformingLazyColumnItemScope.bare(): Modifier {
    val transformation = edge()
    return full().graphicsLayer { with(transformation) { applyContainerTransformation(); applyContentTransformation() } }
}

internal fun TransformingLazyColumnScope.header(@StringRes text: Int) = item { ListHeader(full(), transformation = edge()) { Text(stringResource(text), textAlign = TextAlign.Center) } }

internal fun TransformingLazyColumnScope.header(text: String) = item {
    ListHeader(full(), transformation = edge()) { Text(text, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

internal fun TransformingLazyColumnScope.note(@StringRes text: Int) = note { stringResource(text) }

internal fun TransformingLazyColumnScope.note(text: @Composable () -> String) = item {
    Text(text(), bare().padding(horizontal = 14.dp, vertical = 2.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A line of its own, larger than a note. */
internal fun TransformingLazyColumnScope.line(color: Color = Color.Unspecified, style: @Composable () -> TextStyle = { MaterialTheme.typography.titleMedium }, text: @Composable () -> String) = item {
    Text(text(), bare().padding(horizontal = 12.dp, vertical = 2.dp), color = color, textAlign = TextAlign.Center, style = style())
}

/** An empty screen says what will be there, and how. */
internal fun TransformingLazyColumnScope.empty(@DrawableRes icon: Int, @StringRes title: Int?, text: @Composable () -> String) = item {
    Column(bare().padding(horizontal = 14.dp, vertical = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Icon(painterResource(icon), null, Modifier.size(36.dp), tint = Quiet)
        title?.let { Text(stringResource(it), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall) }
        Text(text(), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun TransformingLazyColumnScope.empty(@DrawableRes icon: Int, @StringRes title: Int?, @StringRes text: Int) = empty(icon, title) { stringResource(text) }

internal fun TransformingLazyColumnScope.action(
    @StringRes label: Int,
    detail: (@Composable () -> String)? = null,
    primary: Boolean = false,
    @DrawableRes icon: Int? = null,
    danger: Boolean = false,
    onClick: () -> Unit,
) = action({ stringResource(label) }, detail, primary, icon, danger, onClick)

internal fun TransformingLazyColumnScope.action(
    label: @Composable () -> String,
    detail: (@Composable () -> String)? = null,
    primary: Boolean = false,
    @DrawableRes icon: Int? = null,
    danger: Boolean = false,
    onClick: () -> Unit,
) = item { Entry(label(), detail?.invoke(), primary, icon, danger, onClick) }

/** A row of a list: with an icon it reads from the left, without one it is centred. */
@Composable
internal fun TransformingLazyColumnItemScope.Entry(
    label: String, detail: String? = null, primary: Boolean = false, @DrawableRes icon: Int? = null, danger: Boolean = false, onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = when {
        primary -> ButtonDefaults.buttonColors(secondaryContentColor = scheme.onPrimary, iconColor = scheme.onPrimary)
        danger -> ButtonDefaults.buttonColors(scheme.errorContainer, scheme.onErrorContainer, scheme.onErrorContainer, scheme.onErrorContainer)
        else -> ButtonDefaults.filledTonalButtonColors(iconColor = scheme.primaryDim, secondaryContentColor = scheme.onSurfaceVariant)
    }
    val align = if (icon == null) TextAlign.Center else TextAlign.Start
    Button(
        onClick, full(), colors = colors, transformation = edge(),
        icon = icon?.let { { Icon(painterResource(it), null, Modifier.size(24.dp)) } },
        secondaryLabel = detail?.let { { Text(it, Modifier.fillMaxWidth(), textAlign = align, maxLines = if (icon == null) 2 else 1, overflow = TextOverflow.Ellipsis) } },
    ) { Text(label, Modifier.fillMaxWidth(), textAlign = align, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

internal fun TransformingLazyColumnScope.toggle(checked: Boolean, @StringRes label: Int, @StringRes detail: Int, enabled: Boolean = true, change: (Boolean) -> Unit) = item {
    SwitchButton(checked, change, full(), enabled = enabled, transformation = edge(), secondaryLabel = { Text(stringResource(detail)) }) { Text(stringResource(label)) }
}

/** Before anything that cannot be undone: a sleeve must not do it. */
@Composable
internal fun Confirm(visible: Boolean, @StringRes question: Int, @StringRes detail: Int? = null, dismiss: () -> Unit, confirm: () -> Unit) = AlertDialog(
    visible, dismiss,
    confirmButton = {
        AlertDialogDefaults.ConfirmButton({
            dismiss()
            confirm()
        })
    },
    title = { Text(stringResource(question), textAlign = TextAlign.Center) },
    dismissButton = { AlertDialogDefaults.DismissButton(dismiss) },
    text = detail?.let { { Text(stringResource(it), textAlign = TextAlign.Center) } },
)

/** Content of a button that is centred although the row is not. */
@Composable
internal fun RowScope.Middle(text: String) = Text(text, Modifier.fillMaxWidth(), textAlign = TextAlign.Center)

/** The voice of the watch, silent again when the screen closes. Null when it has none. */
@Composable
internal fun rememberVoice(): Coach? {
    val context = LocalContext.current
    val voice = remember { if (Coach.hasVoice(context)) Coach(context) else null }
    DisposableEffect(voice) { onDispose { voice?.stop() } }
    return voice
}

/** Reads again while the screen is really in use, and not a moment longer. */
@Composable
internal fun <T> ticking(everyMs: Long, vararg keys: Any?, read: () -> T): State<T> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(read(), lifecycle, *keys) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                value = read()
                delay(everyMs)
            }
        }
    }
}

/** Whoever asked for the quiet, the watch can end it. */
internal fun TransformingLazyColumnScope.quiet(state: WatchState, core: WatchCore) {
    if (state.quiet.phone) {
        note(R.string.quiet_phone)
        action(R.string.vibrate_again, icon = R.drawable.ic_bell) { core.ignorePhoneQuiet() }
    } else {
        toggle(state.quiet.here, R.string.quiet, R.string.quiet_detail, change = core::setQuiet)
    }
}

/** A round button and its name below, which answers to the finger too. */
@Composable
internal fun Labelled(text: String, onClick: () -> Any, button: @Composable () -> Unit) = Column(
    Modifier.pointerInput(onClick) { detectTapGestures { onClick() } }, horizontalAlignment = Alignment.CenterHorizontally,
) {
    button()
    // The button already says it to TalkBack.
    Text(text, Modifier.padding(top = 1.dp).clearAndSetSemantics {}, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
}
