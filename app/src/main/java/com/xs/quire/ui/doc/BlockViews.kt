package com.xs.quire.ui.doc

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.offset
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.xs.quire.data.CraftMd
import com.xs.quire.data.Node
import com.xs.quire.ui.theme.Q
import com.xs.quire.ui.theme.QColors
import com.xs.quire.ui.theme.craftColor
import com.xs.quire.ui.theme.dsp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Text size and weight for Craft's text styles. */
@Composable
fun styleFor(n: Node): TextStyle {
    val c = Q.c
    val family = Q.body
    // Lines inside one block sit closer together than separate blocks, so it's clear where a
    // block ends (Craft does the same).
    val base = TextStyle(fontFamily = family, color = c.text, fontSize = dsp(15.5f), lineHeight = dsp(21f))
    val st = when (n.textStyle) {
        "h1" -> base.copy(fontSize = dsp(25f), lineHeight = dsp(30f), fontWeight = FontWeight.Bold)
        "h2" -> base.copy(fontSize = dsp(20f), lineHeight = dsp(25f), fontWeight = FontWeight.Bold)
        "h3" -> base.copy(fontSize = dsp(17.5f), lineHeight = dsp(22f), fontWeight = FontWeight.SemiBold)
        "h4" -> base.copy(fontSize = dsp(15.5f), fontWeight = FontWeight.Bold)
        "caption" -> base.copy(fontSize = dsp(12f), lineHeight = dsp(16f), color = c.secondary)
        else -> base
    }
    val custom = craftColor(if (c.dark) n.colorDark ?: n.color else n.color)
    var s = if (custom != null && n.textStyle != "caption") st.copy(color = custom) else st
    if (n.listStyle == "task" && n.taskDone) s = s.copy(color = c.secondary, textDecoration = TextDecoration.LineThrough)
    if (n.isQuote) s = s.copy(fontSize = s.fontSize * 1.05f)
    return s
}

/**
 * One block in a page. [number] is the label for numbered lists. [editing] means this is the
 * block with the keyboard.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
// Never skipped: blocks are edited in place, so Compose can't tell from the arguments that one changed.
@androidx.compose.runtime.NonRestartableComposable
fun BlockRow(
    n: Node,
    number: Int,
    editing: Boolean,
    vm: DocViewModel?,
    highlight: Boolean,
    onOpenPage: (Node) -> Unit,
    onImage: (String) -> Unit,
    onLongPress: (Node) -> Unit,
    onBlockLink: (String) -> Unit,
    term: String? = null,
    selected: Boolean = false,
    selecting: Boolean = false,
    onSwipeLeft: (() -> Unit)? = null,
    onSwipeRight: (() -> Unit)? = null,
    onTapSelect: (() -> Unit)? = null,
    /** Document revision: blocks are edited in place, so this tells Compose to redraw them. */
    rev: Int = 0,
) {
    val c = Q.c
    check(rev >= 0)
    val topGap = when (n.textStyle) { "h1" -> 22.dp; "h2" -> 18.dp; "h3" -> 14.dp; "h4" -> 10.dp; else -> 3.dp }
    val bg = when {
        selected -> c.accentSoft
        highlight -> c.accentSoft
        else -> Color.Transparent
    }

    // Craft's gestures: swipe left to select, swipe right to indent. The row follows the finger
    // and springs back.
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Easier than before: a short swipe (or a quick flick) is enough, like Craft on iOS.
    val trigger = with(density) { 30.dp.toPx() }
    val limit = with(density) { 90.dp.toPx() }
    val flick = with(density) { 450.dp.toPx() } // px per second
    val offset = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val swipe = if (editing || (onSwipeLeft == null && onSwipeRight == null)) Modifier else Modifier.pointerInput(n.id, selecting) {
        var crossed = false
        val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
        detectHorizontalDragGestures(
            onDragStart = { crossed = false; tracker.resetTracking() },
            onDragEnd = {
                val o = offset.value
                val v = tracker.calculateVelocity().x
                if (o <= -trigger || (o < 0f && v <= -flick)) onSwipeLeft?.invoke()
                else if (o >= trigger || (o > 0f && v >= flick)) onSwipeRight?.invoke()
                scope.launch { offset.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.65f, stiffness = 500f)) }
            },
            onDragCancel = { scope.launch { offset.animateTo(0f) } },
            onHorizontalDrag = { change, amount ->
                change.consume()
                tracker.addPosition(change.uptimeMillis, change.position)
                val next = (offset.value + amount).coerceIn(if (onSwipeLeft != null) -limit else 0f, if (onSwipeRight != null) limit else 0f)
                if (!crossed && kotlin.math.abs(next) >= trigger) {
                    crossed = true
                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                }
                scope.launch { offset.snapTo(next) }
            },
        )
    }

    Box(Modifier.fillMaxWidth().padding(top = topGap).then(swipe)) {
        // What shows under the row while it's dragged.
        val o = offset.value
        if (o < -4f) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            val p = (-o / trigger).coerceIn(0f, 1f)
            Box(Modifier.padding(end = 10.dp).size((14 + 8 * p).dp).clip(CircleShape)
                .background(if (p >= 1f) c.accent else c.accent.copy(alpha = 0.35f)))
        }
        if (o > 4f) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterStart) {
            val p = (o / trigger).coerceIn(0f, 1f)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Indent",
                tint = if (p >= 1f) c.accent else c.tertiary, modifier = Modifier.padding(start = 4.dp).size(26.dp))
        }

        Row(
            Modifier.fillMaxWidth()
                .offset { androidx.compose.ui.unit.IntOffset(offset.value.toInt(), 0) }
                .clip(RoundedCornerShape(10.dp)).background(bg)
                .padding(start = (n.indent * 22).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                val inner: @Composable () -> Unit = {
                    when (n.type) {
                        "text" -> TextBlock(n, number, editing, vm, onLongPress, onBlockLink, term)
                        "page" -> if (n.isCard) CardBlock(n, onOpenPage, onLongPress) else PageBlock(n, number, vm, onOpenPage, onLongPress, term)
                        "image" -> ImageBlock(n, vm, onImage, onLongPress)
                        "code" -> CodeBlock(n, onLongPress)
                        "line" -> HorizontalDivider(Modifier.padding(vertical = 12.dp).combinedClickable(onClick = {}, onLongClick = { onLongPress(n) }),
                            color = c.separator, thickness = if (n.str("lineStyle") == "strong") 2.dp else 1.dp)
                        "table" -> TableBlock(n)
                        "richUrl" -> LinkCard(n, onLongPress)
                        "file" -> FileRow(n, onLongPress)
                        else -> Unsupported(n, onLongPress)
                    }
                }
                when {
                    n.isCallout -> Box(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(10.dp))
                            .background(calloutColor(n, c)).padding(horizontal = 14.dp, vertical = 10.dp)
                    ) { QuoteWrap(n, inner) }
                    else -> QuoteWrap(n, inner)
                }
                // While selecting, a tap anywhere on the block adds or removes it.
                if (selecting && onTapSelect != null) Box(
                    Modifier.matchParentSize().clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null, onClick = onTapSelect,
                    )
                )
            }
            if (selected) Box(Modifier.padding(start = 8.dp, end = 8.dp).size(13.dp).clip(CircleShape).background(c.accent))
        }
    }
}

@Composable
@androidx.compose.runtime.NonRestartableComposable
private fun QuoteWrap(n: Node, inner: @Composable () -> Unit) {
    if (!n.isQuote) { inner(); return }
    Row(Modifier.height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().padding(vertical = 3.dp).clip(RoundedCornerShape(2.dp))
            .background(craftColor(n.color) ?: Q.c.accent))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) { inner() }
    }
}

private fun calloutColor(n: Node, c: QColors): Color {
    val tint = craftColor(if (c.dark) n.colorDark ?: n.color else n.color) ?: return c.callout
    return tint.copy(alpha = if (c.dark) 0.18f else 0.09f)
}

@Composable
@androidx.compose.runtime.NonRestartableComposable
private fun ListMarker(n: Node, number: Int, vm: DocViewModel?, style: TextStyle) {
    val c = Q.c
    val lineH = with(androidx.compose.ui.platform.LocalDensity.current) { style.lineHeight.toDp() }
    Box(Modifier.width(22.dp).height(lineH), contentAlignment = Alignment.CenterStart) {
        when (n.listStyle) {
            "bullet" -> Box(Modifier.padding(start = 6.dp).size(5.dp).clip(CircleShape).background(style.color.takeIf { it != Color.Unspecified } ?: c.text))
            "numbered" -> Text("$number.", style = style.copy(fontWeight = FontWeight.Medium), maxLines = 1)
            "task" -> {
                val done = n.taskDone
                Box(
                    Modifier.size(17.dp).clip(RoundedCornerShape(5.dp))
                        .background(if (done) c.accent else Color.Transparent)
                        .border(1.5.dp, if (done) c.accent else c.tertiary, RoundedCornerShape(5.dp))
                        .clickable(enabled = vm != null) { vm?.toggleTask(n) },
                    contentAlignment = Alignment.Center,
                ) { if (done) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
@androidx.compose.runtime.NonRestartableComposable
private fun TextBlock(
    n: Node, number: Int, editing: Boolean, vm: DocViewModel?,
    onLongPress: (Node) -> Unit, onBlockLink: (String) -> Unit, term: String?,
) {
    val c = Q.c
    val style = styleFor(n)
    val renderer = remember(c) { InlineRenderer(c, onBlockLink) }
    Row(Modifier.fillMaxWidth()) {
        if (n.listStyle != null) Box(Modifier.padding(top = 6.dp)) { ListMarker(n, number, vm, style) }
        if (editing && vm != null) {
            val fr = remember { FocusRequester() }
            BasicTextField(
                value = vm.field,
                onValueChange = { v -> vm.onFieldChange(n.id, v) },
                textStyle = style,
                cursorBrush = SolidColor(c.accent),
                visualTransformation = remember(renderer) { MarkdownVisualTransformation(renderer) },
                modifier = Modifier.weight(1f).focusRequester(fr).padding(vertical = 6.dp),
            )
            LaunchedEffect(n.id) { runCatching { fr.requestFocus() } }
        } else {
            val body = CraftMd.parse(n).body
            val text = remember(n.markdown, c, term) { renderer.render(body, raw = false).withTerm(term, c.highlight) }
            Text(
                text = if (body.isEmpty()) androidx.compose.ui.text.AnnotatedString(" ") else text,
                style = style,
                modifier = Modifier.weight(1f).heightIn(min = 25.dp).padding(vertical = 6.dp)
                    .combinedClickable(
                        interactionSource = null, indication = null,
                        onClick = { vm?.focus(n) },
                        onLongClick = { onLongPress(n) },
                    ),
            )
        }
    }
}

/**
 * A sub-page, drawn the way Craft does: a small thumbnail of the page's contents, the title,
 * and a grey line previewing what's inside.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
@androidx.compose.runtime.NonRestartableComposable
private fun PageBlock(n: Node, number: Int, vm: DocViewModel?, onOpenPage: (Node) -> Unit, onLongPress: (Node) -> Unit, term: String?) {
    val c = Q.c
    val style = styleFor(n)
    val title = CraftMd.plain(CraftMd.parse(n).body).ifBlank { "Untitled" }
    val preview = remember(n, n.children.size) { pagePreview(n) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = { onOpenPage(n) }, onLongClick = { onLongPress(n) })
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (n.listStyle != null) Box(Modifier.align(Alignment.Top).padding(top = 6.dp)) { ListMarker(n, number, vm, style) }
        PageThumb(n, vm)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                androidx.compose.ui.text.AnnotatedString(title).withTerm(term, c.highlight),
                style = style.copy(fontWeight = FontWeight.Medium, textDecoration = null),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (preview.isNotBlank()) Text(
                preview, fontSize = dsp(13.5f), lineHeight = dsp(18f), color = c.secondary, fontFamily = Q.body,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

/** Craft-style one-line summary of a page: its first blocks joined with " · ". */
fun pagePreview(n: Node): String {
    val parts = mutableListOf<String>()
    for (ch in n.children) {
        val t = when (ch.type) {
            "table" -> "Table"
            "image" -> "Image"
            "file" -> ch.str("fileName") ?: "File"
            "line" -> ""
            else -> CraftMd.plainBlock(ch)
        }.replace('\n', ' ').trim()
        if (t.isNotEmpty()) parts += t
        if (parts.joinToString(" · ").length > 120) break
    }
    return parts.joinToString(" · ")
}

/** Miniature of a page's first blocks, like the page icons in Craft. */
@Composable
@androidx.compose.runtime.NonRestartableComposable
fun PageThumb(n: Node, vm: DocViewModel?, width: Int = 30, height: Int = 40) {
    val c = Q.c
    val ink = if (c.dark) Color(0xFF8E8E94) else Color(0xFF6E6E74)
    val faint = if (c.dark) Color(0xFF5A5A60) else Color(0xFFC9C9CE)
    Box(
        Modifier.size(width.dp, height.dp)
            .shadow(1.5.dp, RoundedCornerShape(5.dp))
            .clip(RoundedCornerShape(5.dp))
            .background(if (c.dark) Color(0xFF2A2A2E) else Color.White)
            .border(0.75.dp, c.separator, RoundedCornerShape(5.dp))
            .padding(horizontal = 4.dp, vertical = 5.dp)
    ) {
        Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.5.dp)) {
            var used = 0
            for (ch in n.children) {
                if (used >= 7) break
                val indent = (ch.indent * 3).dp
                when {
                    ch.type == "image" -> {
                        CraftImage(ch.url, vm, ContentScale.Crop,
                            Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(1.5.dp)))
                        used += 3
                    }
                    ch.type == "table" -> {
                        Column(Modifier.fillMaxWidth().border(0.75.dp, faint, RoundedCornerShape(1.dp))) {
                            repeat(3) { r ->
                                Row(Modifier.fillMaxWidth().height(3.dp)) {
                                    repeat(3) { k ->
                                        Box(Modifier.weight(1f).fillMaxHeight().border(0.25.dp, faint))
                                    }
                                }
                            }
                        }
                        used += 3
                    }
                    ch.type == "line" -> {}
                    else -> {
                        val len = CraftMd.plainBlock(ch).length
                        val frac = (0.35f + len / 70f).coerceAtMost(1f)
                        val heading = CraftMd.headingLevel(ch.textStyle) != null
                        Row(Modifier.fillMaxWidth().padding(start = indent), verticalAlignment = Alignment.CenterVertically) {
                            if (ch.listStyle != null || ch.isPage) {
                                Box(Modifier.size(2.dp).clip(CircleShape).background(ink))
                                Spacer(Modifier.width(2.dp))
                            }
                            Box(
                                Modifier.fillMaxWidth(frac).height(if (heading) 2.5.dp else 1.75.dp)
                                    .clip(RoundedCornerShape(1.dp)).background(if (heading) ink else faint)
                            )
                        }
                        used += 1
                    }
                }
            }
            if (used == 0) repeat(3) { i ->
                Box(Modifier.fillMaxWidth(if (i == 2) 0.6f else 1f).height(1.75.dp).background(faint))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
@androidx.compose.runtime.NonRestartableComposable
private fun CardBlock(n: Node, onOpenPage: (Node) -> Unit, onLongPress: (Node) -> Unit) {
    val c = Q.c
    val title = CraftMd.plain(CraftMd.parse(n).body).ifBlank { "Untitled" }
    val preview = n.children.asSequence().map { CraftMd.plainBlock(it) }.filter { it.isNotBlank() }.take(3).joinToString("\n")
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(14.dp))
            .background(if (c.dark) c.callout else Color.White)
            .border(1.dp, c.separator, RoundedCornerShape(14.dp))
            .combinedClickable(onClick = { onOpenPage(n) }, onLongClick = { onLongPress(n) })
            .padding(16.dp)
    ) {
        Text(title, fontSize = dsp(16.5f), fontWeight = FontWeight.SemiBold, color = c.text, fontFamily = Q.body)
        if (preview.isNotBlank()) Text(preview, fontSize = dsp(13f), color = c.secondary, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp), fontFamily = Q.body)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
@androidx.compose.runtime.NonRestartableComposable
private fun ImageBlock(n: Node, vm: DocViewModel?, onImage: (String) -> Unit, onLongPress: (Node) -> Unit) {
    val url = n.url
    CraftImage(
        url = url, vm = vm, contentScale = ContentScale.FillWidth, showError = true,
        description = n.str("altText"),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(10.dp))
            .background(Q.c.code).heightIn(min = 60.dp)
            .combinedClickable(onClick = { url?.let { u -> onImage(vm?.mediaFor(u)?.let { "file://" + it.absolutePath } ?: u) } },
                onLongClick = { onLongPress(n) }),
    )
}

/**
 * An image from Craft: the copy saved on the phone if there is one, else the web address.
 * If the saved copy can't be read it is thrown away and the web address is tried. If that fails
 * too, [showError] puts the reason in the box, and a tap on "Retry" tries again.
 */
@Composable
fun CraftImage(
    url: String?, vm: DocViewModel?, contentScale: ContentScale, modifier: Modifier,
    showError: Boolean = false, description: String? = null,
) {
    val local = remember(url) { vm?.mediaFor(url) }
    var remote by remember(url) { mutableStateOf(local == null) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    var attempt by remember(url) { mutableStateOf(0) }
    val model: Any? = if (!remote && local != null) local else url
    Box(modifier, contentAlignment = Alignment.Center) {
        androidx.compose.runtime.key(attempt, remote) {
            AsyncImage(
                model = model,
                contentDescription = description,
                contentScale = contentScale,
                modifier = if (contentScale == ContentScale.FillWidth) Modifier.fillMaxWidth() else Modifier.fillMaxSize(),
                onSuccess = { error = null },
                onError = { st ->
                    if (!remote) {
                        runCatching { local?.delete() }
                        remote = true
                    } else {
                        error = st.result.throwable.message ?: st.result.throwable.javaClass.simpleName
                    }
                },
            )
        }
        if (showError) when {
            url == null -> Text("Image has no address", color = Q.c.tertiary, fontSize = 13.sp)
            error != null -> Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Image couldn't load", color = Q.c.secondary, fontSize = 14.sp)
                Text(error!!.take(120), color = Q.c.tertiary, fontSize = 11.sp, maxLines = 2)
                Text("Retry", color = Q.c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(6.dp))
                        .clickable { error = null; attempt++ }.padding(horizontal = 10.dp, vertical = 4.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
@androidx.compose.runtime.NonRestartableComposable
private fun CodeBlock(n: Node, onLongPress: (Node) -> Unit) {
    val c = Q.c
    val code = n.str("rawCode") ?: n.markdown.removePrefix("```").removeSuffix("```")
    Box(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(8.dp)).background(c.code)
            .combinedClickable(onClick = {}, onLongClick = { onLongPress(n) })
            .horizontalScroll(rememberScrollState()).padding(12.dp)
    ) {
        Text(code, fontFamily = FontFamily.Monospace, fontSize = dsp(13f), color = c.text, lineHeight = dsp(18.5f))
    }
}

@Composable
@androidx.compose.runtime.NonRestartableComposable
private fun TableBlock(n: Node) {
    val c = Q.c
    val rows = (n.fields["rows"] as? JsonArray)?.map { r ->
        (r as? JsonArray)?.map { cell -> ((cell as? JsonObject)?.get("value") as? JsonPrimitive)?.contentOrNull ?: "" } ?: emptyList()
    } ?: emptyList()
    if (rows.isEmpty()) { Unsupported(n) {}; return }
    Column(
        Modifier.padding(vertical = 6.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, c.separator, RoundedCornerShape(8.dp))
            .horizontalScroll(rememberScrollState())
    ) {
        rows.forEachIndexed { ri, row ->
            Row(Modifier.background(if (ri == 0) c.code else Color.Transparent)) {
                row.forEach { cell ->
                    Text(cell, fontSize = dsp(13f), color = c.text, fontWeight = if (ri == 0) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.widthIn(min = 90.dp, max = 240.dp).padding(horizontal = 10.dp, vertical = 8.dp))
                }
            }
            if (ri < rows.lastIndex) HorizontalDivider(color = c.separator, thickness = 0.5.dp)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.TableChart, null, tint = c.tertiary, modifier = Modifier.size(12.dp))
        Text(" Tables are view-only here", fontSize = 11.sp, color = c.tertiary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
@androidx.compose.runtime.NonRestartableComposable
private fun LinkCard(n: Node, onLongPress: (Node) -> Unit) {
    val c = Q.c
    val ctx = LocalContext.current
    val url = n.url ?: ""
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(12.dp))
            .border(1.dp, c.separator, RoundedCornerShape(12.dp))
            .combinedClickable(onClick = { openUrl(ctx, url) }, onLongClick = { onLongPress(n) })
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Link, null, tint = c.accent)
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Text(n.str("title") ?: url, fontWeight = FontWeight.SemiBold, color = c.text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            n.str("description")?.let { Text(it, color = c.secondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Text(Uri.parse(url).host ?: url, color = c.tertiary, fontSize = 12.sp, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
@androidx.compose.runtime.NonRestartableComposable
private fun FileRow(n: Node, onLongPress: (Node) -> Unit) {
    val c = Q.c
    val ctx = LocalContext.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp)).background(c.code)
            .combinedClickable(onClick = { n.url?.let { openUrl(ctx, it) } }, onLongClick = { onLongPress(n) })
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.AttachFile, null, tint = c.accent)
        Text(n.str("fileName") ?: "File", color = c.text, fontSize = 15.sp, modifier = Modifier.padding(start = 10.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
@androidx.compose.runtime.NonRestartableComposable
private fun Unsupported(n: Node, onLongPress: (Node) -> Unit) {
    val c = Q.c
    val label = when (n.type) {
        "collection" -> "Collection"
        "whiteboard" -> "Whiteboard"
        "video" -> "Video"
        else -> n.type.replaceFirstChar { it.uppercase() }
    }
    Text(
        "$label · open in Craft to view",
        color = c.secondary, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(8.dp)).background(c.code)
            .combinedClickable(onClick = {}, onLongClick = { onLongPress(n) }).padding(12.dp),
    )
}

fun openUrl(ctx: android.content.Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
