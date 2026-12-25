package com.evexhaust.android.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.evexhaust.android.session.RideMode
import org.junit.Assert.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import kotlin.math.abs

// Independent xhdpi expectations; tolerances and injected offsets are native pixels.
private const val PX = 2f
private const val SIDE = 16 * PX
private const val GAP = 8 * PX
private const val HIT = 48 * PX
private const val FACE = 40 * PX
private const val SCALE = 1.3f
private const val RING = "simulator_speed_ring"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ko-rKR-w360dp-h800dp-xhdpi")
class GeometryV5Test {
    @get:Rule val compose = createComposeRule()

    private fun render(content: @Composable () -> Unit) {
        compose.setContent {
            val density = Density(LocalDensity.current.density, SCALE)
            CompositionLocalProvider(LocalDensity provides density, LocalCockpitReducedMotionOverride provides true) {
                EvExhaustTheme { Column(Modifier.fillMaxSize().testTag("viewport")) { content() } }
            }
        }
        assertEquals(Rect(0f, 0f, 360 * PX, 800 * PX), bounds("viewport"))
    }

    private fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed()
    private fun bounds(tag: String) = node(tag).fetchSemanticsNode().boundsInRoot

    private fun radius(tag: String, shape: Shape): Float {
        val layout = node(tag).fetchSemanticsNode()
        val info = layout.layoutInfo
        val outline = shape.createOutline(layout.size.toSize(), info.layoutDirection, info.density)
        check(outline is Outline.Rounded && outline.roundRect.isSimple) { "$tag: expected uniform rounded corners" }
        return outline.roundRect.topLeftCornerRadius.x.also {
            println("EV5 $tag size=${layout.size} dpScale=${info.density.density} dir=${info.layoutDirection} radiusPx=$it")
        }
    }

    // For uniform radii, deflating the two rectangles gives all four corner centres in root coordinates.
    private fun Rect.corners() = listOf(topLeft, topRight, bottomLeft, bottomRight)
    private fun displacement(a: Rect, b: Rect) = a.corners().zip(b.corners()).maxOf { (p, q) -> (p - q).getDistance() }

    private fun tolerance(error: Float, rule: String) = if (error > 1f) rule else "PASS"
    private fun observed(measurement: String, code: String) = code.also { println("EV5 $measurement code=$it") }

    private fun clearance(gapPx: Float?) = when {
        gapPx == null -> "UNMEASURED"
        gapPx < 0f -> "HB7"
        gapPx < GAP -> "Major #2"
        else -> "PASS"
    }

    private fun grid(rows: List<Rect>): String {
        val sides = listOf(rows.map { it.left }, rows.map { 360 * PX - it.right })
        // Include the token in each spread so moving every row together cannot hide drift.
        return observed("rowInsetsPx=$sides", tolerance(sides.maxOf { (it + SIDE).max() - (it + SIDE).min() }, "ROW_INSET"))
    }

    private fun label(cell: String, text: String): String {
        val item = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag(cell)), useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        item.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val l = layouts.single()
        assertEquals(SCALE, l.layoutInput.density.fontScale, 0f)
        val end = l.getLineEnd(0, visibleEnd = true)
        val dy = abs(item.fetchSemanticsNode().boundsInRoot.center.y - bounds(cell).center.y)
        val code = when {
            l.lineCount != 1 -> "WRAP"
            l.hasVisualOverflow || l.isLineEllipsized(0) || end != text.length -> "CLIP"
            else -> tolerance(dy, "CENTER_Y")
        }
        return observed("$cell lines=${l.lineCount} overflow=${l.hasVisualOverflow} ellipsis=${l.isLineEllipsized(0)} " +
            "visible=$end/${text.length} centerDyPx=$dy scale=${l.layoutInput.density.fontScale}", code)
    }

    @Test fun nestedCornersAndClampedBadgeUseEffectiveRadii() {
        val outer = RoundedCornerShape(20.dp)
        val card = CockpitShapes.card
        render {
            for (dx in 0..2) Box(Modifier.size(104.dp, 56.dp).testTag("outer$dx").background(Color.White, outer).padding(4.dp)) {
                Box(Modifier.offset { IntOffset(dx, 0) }.fillMaxSize().testTag("inner$dx").background(Color.Blue, card))
            }
            // EV's 16dp card has a nominal 28px radius at 280dpi. Only the badge height changes.
            CompositionLocalProvider(LocalDensity provides Density(1.75f, SCALE)) {
                for (h in listOf(56, 50)) Box(Modifier.size(80.dp, (h / 1.75f).dp).testTag("badge$h").background(Color.Blue, card))
            }
        }
        for ((dx, expected) in listOf("PASS", "PASS", "CORNER_CENTER").withIndex()) {
            val a = radius("outer$dx", outer)
            val b = radius("inner$dx", card)
            assertEquals(listOf(20 * PX, 16 * PX), listOf(a, b))
            val error = displacement(bounds("outer$dx").deflate(a), bounds("inner$dx").deflate(b))
            assertEquals(dx.toFloat(), error, 0f)
            assertEquals(expected, observed("dx=$dx centerErrorPx=$error", tolerance(error, "CORNER_CENTER")))
        }
        for ((h, expected) in listOf(56 to "PASS", 50 to "RADIUS")) {
            assertEquals(h.toFloat(), bounds("badge$h").height, 0f)
            val error = abs(radius("badge$h", card) - 28f)
            assertEquals(if (h == 50) 3f else 0f, error, 0.001f)
            assertEquals(expected, observed("badge=$h radiusErrorPx=$error", tolerance(error, "RADIUS")))
        }
    }

    @Test fun koreanRowsDistinguishWrappingClippingAndDrift() {
        val text = "한글 한글"
        val samples = listOf("wide", "wrap", "clip", "down", "drift")
        render {
            for (id in samples) {
                val width = if (id == "wrap" || id == "clip") 56.dp else 160.dp
                Box(Modifier.padding(horizontal = 16.dp).offset { IntOffset(if (id == "drift") 2 else 0, 0) }
                    .fillMaxWidth().height(80.dp).testTag(id), contentAlignment = Alignment.Center) {
                    Text(text, Modifier.width(width).offset { IntOffset(0, if (id == "down") 2 else 0) }, fontSize = 16.sp,
                        maxLines = if (id == "clip") 1 else 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        assertEquals(listOf("PASS", "WRAP", "CLIP", "CENTER_Y", "PASS"), samples.map { label(it, text) })
        assertEquals("ROW_INSET", grid(listOf(bounds("wide"), bounds("drift"))))
    }

    private val events = mutableListOf<String>()
    private val actions = DashboardActions(
        onSimulatorTakeoffPulse = { events += "launch" }, onTogglePhoneSpeakerPreview = { events += "phone" },
        onToggleStartStop = { events += "ignition" }, onSimulatorSpeedChange = { events += "speed" },
        onVolumeChange = { events += "volume" },
    )
    private fun dashboard() = render { EvExhaustDashboardScreen(RiderDashboardUiState(selectedMode = RideMode.SIMULATOR), actions) }

    private fun tap(point: Offset): String {
        node("viewport").performTouchInput { click(point) }
        return compose.runOnIdle { events.joinToString().also { events.clear() } }
    }

    private fun target(tag: String) = node(tag).fetchSemanticsNode().touchBoundsInRoot.also {
        println("EV5 target=$tag rectPx=$it")
        assertTrue("$tag $it", minOf(it.width, it.height) >= HIT)
    }

    private fun stackedLabel(cell: String, text: String): String {
        val item = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag(cell)), useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        item.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val l = layouts.single()
        assertEquals(SCALE, l.layoutInput.density.fontScale, 0f)
        val end = l.getLineEnd(0, visibleEnd = true)
        val itemBounds = item.fetchSemanticsNode().boundsInRoot
        val cellBounds = bounds(cell)
        val inside = itemBounds.top >= cellBounds.top && itemBounds.bottom <= cellBounds.bottom &&
            itemBounds.left >= cellBounds.left && itemBounds.right <= cellBounds.right
        val code = when {
            l.lineCount != 1 -> "WRAP"
            l.hasVisualOverflow || l.isLineEllipsized(0) || end != text.length -> "CLIP"
            !inside -> "BOUNDS"
            else -> "PASS"
        }
        return observed("$cell lines=${l.lineCount} overflow=${l.hasVisualOverflow} ellipsis=${l.isLineEllipsized(0)} " +
            "visible=$end/${text.length} inside=$inside scale=${l.layoutInput.density.fontScale}", code)
    }

    @Test fun cockpitLabelsAndFiveRowsRespectKoreanGrid() = with(DashboardTestTags) {
        dashboard()
        val labels = mapOf(
            "hud_peak" to "60 피크",
            "hud_launch_face" to "출발",
            "hud_phone_face" to "폰 출력",
            "hud_limit" to HudTokens.limitLabel,
            "mode_selector" to "시뮬레이터",
        )
        for ((cell, text) in labels) assertEquals(cell, "PASS", label(cell, text))
        val toggleLabels = mapOf(
            IDLE_ENGINE_SOUND_SWITCH to "정차 배기음",
            MAIN_VIRTUAL_SHIFT_SWITCH to "기어 변속",
            MAIN_THROTTLE_RESPONSE_SWITCH to "스로틀",
        )
        for ((cell, text) in toggleLabels) assertEquals(cell, "PASS", stackedLabel(cell, text))
        val hud = Rect(bounds("hud_peak").topLeft, bounds("hud_limit").bottomRight)
        val rows = listOf(target("preset_selector"), target("mode_selector"), bounds(VOLUME_MUTE_ROW), bounds(IDLE_ENGINE_ROW))
        assertEquals("PASS", grid(listOf(hud) + rows))
        for ((a, b) in rows.zipWithNext()) assertEquals("PASS", clearance(b.top - a.bottom))
        val idleTarget = target(IDLE_ENGINE_SOUND_SWITCH)
        val shiftTarget = target(MAIN_VIRTUAL_SHIFT_SWITCH)
        val throttleTarget = target(MAIN_THROTTLE_RESPONSE_SWITCH)
        assertEquals("PASS", clearance(shiftTarget.left - idleTarget.right))
        assertEquals("PASS", clearance(throttleTarget.left - shiftTarget.right))
        val rail = bounds(VOLUME_SLIDER)
        val taps = listOf(-48.5f, -47.5f, 47.5f, 48.5f).map { tap(rail.center + Offset(it, it)) }
        println("EV5 sliderLayoutPx=$rail edgeTaps=$taps")
        assertEquals(listOf("", "volume", "volume", ""), taps)
        assertEquals("PASS", clearance(rail.left - target(MUTE_BUTTON).right))
    }

    @Test fun simulatorTouchApronsDispatchAndGapIsInert() = with(DashboardTestTags) {
        dashboard()
        val launch = target(SIMULATOR_TAKEOFF_BUTTON)
        val phone = target(PHONE_SPEAKER_PREVIEW_SWITCH)
        for ((id, hit) in listOf("launch" to launch, "phone" to phone)) {
            val face = bounds("hud_${id}_face")
            assertEquals(FACE, face.height, 0f)
            assertEquals(hit.center, face.center)
            assertTrue(hit.top + 1 < face.top && hit.bottom - 1 > face.bottom)
            val taps = listOf(hit.top + 1, hit.center.y, hit.bottom - 1).map { tap(Offset(hit.center.x, it)) }
            println("EV5 $id facePx=$face topMiddleBottom=$taps")
            assertEquals(List(3) { id }, taps)
        }
        val gap = phone.left - launch.right
        assertEquals("PASS", clearance(gap))
        val points = listOf(launch.right - 0.5f) + List(gap.toInt()) { launch.right + it + 0.5f } + (phone.left + 0.5f)
        val hits = points.map { tap(Offset(it, launch.center.y)) }.also { println("EV5 gapPx=$gap hits=$it") }
        assertEquals(listOf("launch") + List(gap.toInt()) { "" } + "phone", hits)
    }

    // Search the live speed callback in tenths of a pixel, not the visible bezel or its bounding box.
    private fun innerEdge(widthCode: String = "PASS"): Float? {
        val dial = target(RING)
        val outer = dial.width / 2 - GAP
        fun probe(r: Float, angle: Float = 0f) = tap(dial.center + radialUnit(angle) * r)
        if (probe(outer - 1f) != "speed") return null
        var lo = 0
        var hi = ((outer - 1f) * 10).toInt()
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (probe(mid / 10f) == "speed") hi = mid else lo = mid
        }
        val inner = hi / 10f
        val edges = listOf(inner - 0.5f, inner + 0.5f, outer - 0.5f, outer + 0.5f)
        val hits = listOf(0f, 180f, 270f).map { angle -> edges.map { probe(it, angle) } }
        assertEquals(widthCode, observed("ringPx=$edges rays=$hits bandWidthPx=${outer - inner}", if (outer - inner < HIT) "TARGET" else "PASS"))
        assertEquals(List(3) { listOf("", "speed", "speed", "") }, hits)
        assertEquals(listOf("speed", "", "", "", "speed"), listOf(44f, 46f, 90f, 134f, 136f).map { probe(outer - 4, it) })
        return inner
    }

    // Concentric disc vs active arc: every admitted ray has the same signed shortest separation.
    private fun discGap(tag: String, inner: Float?): String {
        val center = target(tag).center
        assertEquals(bounds(RING).center, center)
        val r = radius(tag, CircleShape)
        assertEquals("ignition", tap(center + Offset(r - 0.5f, 0f)))
        assertNotEquals("ignition", tap(center + Offset(r + 0.5f, 0f)))
        val gap = inner?.minus(r)
        return observed("$tag innerPx=$inner signedGapPx=$gap", clearance(gap))
    }

    @Test fun realSimulatorDetectsSubEightDpSeparation() = with(DashboardTestTags) {
        dashboard()
        assertEquals("Major #2", discGap(START_STOP_BUTTON, innerEdge("TARGET")))
        val ring = bounds(RING)
        assertEquals("speed", tap(ring.center + Offset(100f, -100f)))
        val rail = target("${THROTTLE_VERTICAL_METER}_rail")
        assertTrue(ring.center.y in rail.top..rail.bottom)
        assertEquals("PASS", clearance(ring.left + GAP - rail.right))
        assertEquals("speed", tap(Offset(rail.right - 0.5f, ring.center.y)))
        val gear = target(SETTINGS_BUTTON)
        val ray = gear.center - ring.center
        val unit = ray / ray.getDistance()
        val outer = ring.width / 2 - GAP
        assertEquals("speed", tap(ring.center + unit * (outer - 0.5f)))
        tap(gear.center - unit * (gear.width / 2 + 0.5f))
        node(SETTINGS_BUTTON)
        tap(gear.center - unit * (gear.width / 2 - 0.5f))
        target(CLOSE_SETTINGS)
        val gap = ray.getDistance() - outer - gear.width / 2
        assertEquals("PASS", observed("gearGapPx=$gap", clearance(gap)))
    }

    @Test fun annulusDistinguishesIntrusionFourEightAndMissingDispatch() {
        var diameter by mutableIntStateOf(0)
        var active by mutableStateOf(true)
        render {
            Box(Modifier.size(250.dp), contentAlignment = Alignment.Center) {
                if (active) SimulatorRing(0f, actions.onSimulatorSpeedChange, Modifier.matchParentSize())
                else Box(Modifier.matchParentSize().testTag(RING))
                if (diameter > 0) Box(Modifier.size(diameter.dp).clip(CircleShape).testTag("disc")
                    .background(Color.Blue).clickable(onClick = actions.onToggleStartStop))
            }
        }
        // Probe the unoccluded ring first. The same point must switch ownership when the disc intrudes.
        val inner = innerEdge()
        val witness = bounds(RING).center + Offset(136.5f, 0f)
        assertEquals("speed", tap(witness))
        for ((size, expected) in listOf(140 to "HB7", 128 to "Major #2", 120 to "PASS")) {
            diameter = size
            assertEquals(expected, discGap("disc", inner))
            assertEquals(if (size == 140) "ignition" else "speed", tap(witness))
        }
        active = false
        assertEquals("UNMEASURED", discGap("disc", innerEdge()))
    }
}
