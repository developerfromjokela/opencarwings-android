package com.developerfromjokela.opencarwings.ui.elements

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.google.android.filament.LightManager
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.View as FilamentView
import dev.romainguy.kotlin.math.Float2
import io.github.sceneview.SceneView
import io.github.sceneview.SurfaceType
import io.github.sceneview.math.Color
import io.github.sceneview.math.Direction
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberEnvironment
import io.github.sceneview.rememberEnvironmentLoader
import io.github.sceneview.rememberFillLightNode
import io.github.sceneview.rememberMainLightNode
import io.github.sceneview.rememberModelInstance
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberOnGestureListener
import io.github.sceneview.rememberRenderInvalidator
import io.github.sceneview.rememberView
import io.github.sceneview.material.materialOrNull
import io.github.sceneview.node.ModelNode
import io.github.sceneview.node.Node
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

enum class Leaf3DPose { Status, TopDown }

enum class TurnSignalPattern(
    val flashCount: Int,
    val riseMs: Int,
    val onHoldMs: Long,
    val fallMs: Int,
    val gapMs: Long
) {
    LOCK(flashCount = 2, riseMs = 45, onHoldMs = 240L, fallMs = 115, gapMs = 170L),
    UNLOCK(flashCount = 1, riseMs = 55, onHoldMs = 340L, fallMs = 150, gapMs = 0L)
}

data class TurnSignalTrigger(
    val pattern: TurnSignalPattern,
    val id: Long
)

internal const val ALERT_DOOR_UNLOCK = 12
internal const val ALERT_DOOR_LOCK = 13

internal fun resolveTurnSignalPatternForAlert(alertType: Int): TurnSignalPattern? = when (alertType) {
    ALERT_DOOR_UNLOCK -> TurnSignalPattern.UNLOCK
    ALERT_DOOR_LOCK -> TurnSignalPattern.LOCK
    else -> null
}

data class Leaf3DCarState(
    val modelAssetPath: String = "models/ze1.glb",
    val carColor: String? = null,
    val isPluggedIn: Boolean = false,
    val isCharging: Boolean = false,
    val isQuickCharging: Boolean = false,
    val isChargingInterrupted: Boolean = false,
    val isMoving: Boolean = false,
    val isReverse: Boolean = false,
    val isHeadlightsOn: Boolean = false,
    val batterySocPercent: Float = 0f,
    val isClimateOn: Boolean = false,
    val isChargeTimerActive: Boolean = false
) {
    val isChargeDoorOpen: Boolean
        get() = isPluggedIn || isCharging || isQuickCharging || isChargingInterrupted
    val lightsActive: Boolean
        get() = isHeadlightsOn || isMoving
}

class Leaf3DHost(activity: ComponentActivity) {
    var pose by mutableStateOf(Leaf3DPose.Status)
    var carState by mutableStateOf(Leaf3DCarState())
    var interactionEnabled by mutableStateOf(false)
    private var turnSignalSeq = 0L
    var turnSignalTrigger by mutableStateOf<TurnSignalTrigger?>(null)
    var owner: String? = null
        private set

    fun flashHazards(pattern: TurnSignalPattern = TurnSignalPattern.LOCK) {
        if (owner == null) return
        turnSignalTrigger = TurnSignalTrigger(pattern = pattern, id = ++turnSignalSeq)
    }

    val composeView: ComposeView = ComposeView(activity).apply {
        isClickable = false
        isFocusable = false
        isFocusableInTouchMode = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS

        setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnLifecycleDestroyed(activity)
        )
        setViewTreeLifecycleOwner(activity)
        setViewTreeViewModelStoreOwner(activity)
        setViewTreeSavedStateRegistryOwner(activity)
        setContent {
            Leaf3DScene(
                host = this@Leaf3DHost,
                interactionEnabled = interactionEnabled
            )
        }
    }

    fun claim(
        container: ViewGroup,
        slotId: String,
        pose: Leaf3DPose,
        interactive: Boolean = false
    ) {
        owner = slotId
        this.pose = pose
        interactionEnabled = interactive
        applyInteractionPolicy(interactive)

        val current = composeView.parent as? ViewGroup
        if (current !== container) {
            current?.removeView(composeView)
            container.addView(
                composeView,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        composeView.visibility = View.VISIBLE
    }

    fun release() {
        owner = null
        interactionEnabled = false
        composeView.visibility = View.GONE
        (composeView.parent as? ViewGroup)?.removeView(composeView)
    }

    private fun applyInteractionPolicy(enabled: Boolean) {
        if (enabled) {
            composeView.setOnTouchListener(null)
            composeView.setOnGenericMotionListener(null)
            composeView.setOnHoverListener(null)
        } else {
            composeView.setOnTouchListener { _, _ -> true }
            composeView.setOnGenericMotionListener { _, _ -> true }
            composeView.setOnHoverListener { _, _ -> true }
        }
    }
}

/**
 * Claims the gesture for the car only when it is mostly horizontal (or a pinch).
**/
class CarSlot @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var decided = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                decided = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                decided = true
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (!decided) {
                val dx = abs(ev.x - downX)
                val dy = abs(ev.y - downY)
                if (dx > slop || dy > slop) {
                    decided = true
                    val vertical = dy > dx && ev.pointerCount == 1
                    parent?.requestDisallowInterceptTouchEvent(!vertical)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                decided = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return super.dispatchTouchEvent(ev)
    }
}

private data class OrbitHome(val yaw: Float, val pitch: Float, val radius: Float)

private data class OrbitGoal(
    val yaw: Float,
    val pitch: Float,
    val radius: Float,
    val target: Position,
    val fov: Float,
    val modelYaw: Float
)

private val STATUS_TARGET = Position(x = 0.155f, y = -0.134f, z = 0f)
private val STATUS_EYE = Position(x = 0.049f, y = 0.257f, z = 1.012f)

private fun statusHome(): OrbitHome {
    val dx = STATUS_EYE.x - STATUS_TARGET.x
    val dy = STATUS_EYE.y - STATUS_TARGET.y
    val dz = STATUS_EYE.z - STATUS_TARGET.z
    val radius = sqrt(dx * dx + dy * dy + dz * dz)
    return OrbitHome(
        yaw = atan2(dx, dz),
        pitch = asin((dy / radius).coerceIn(-1f, 1f)),
        radius = radius
    )
}

/** Filament's default sensor height is 24mm. */
private fun focalLengthForFov(fovDeg: Float): Double {
    val half = Math.toRadians(fovDeg / 2.0)
    return 24.0 / (2.0 * tan(half))
}

private fun eyePosition(yaw: Float, pitch: Float, radius: Float, target: Position): Position {
    val cp = cos(pitch)
    val sp = sin(pitch)
    return Position(
        x = target.x + radius * cp * sin(yaw),
        y = target.y + radius * sp,
        z = target.z + radius * cp * cos(yaw)
    )
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

private fun lerpPos(a: Position, b: Position, t: Float) = Position(
    x = lerp(a.x, b.x, t),
    y = lerp(a.y, b.y, t),
    z = lerp(a.z, b.z, t)
)

@Composable
private fun Leaf3DScene(host: Leaf3DHost, interactionEnabled: Boolean = host.interactionEnabled) {
    val state = host.carState
    val pose = host.pose
    val home = remember { statusHome() }

    val engine = rememberEngine()
    val view = rememberView(engine)
    val modelLoader = rememberModelLoader(engine)
    val environmentLoader = rememberEnvironmentLoader(engine)
    val renderInvalidator = rememberRenderInvalidator()
    val modelInstance = rememberModelInstance(modelLoader, state.modelAssetPath)
    var rig by remember(state.modelAssetPath) { mutableStateOf<Ze1RigHandles?>(null) }
    var modelNodeRef by remember(state.modelAssetPath) { mutableStateOf<ModelNode?>(null) }
    val isZe0 = state.modelAssetPath.contains("ze0", ignoreCase = true)

    val baseEnvironment = rememberEnvironment(environmentLoader, isOpaque = false)
    val environment = remember(baseEnvironment) {
        baseEnvironment.apply { indirectLight?.intensity = 14_500f }
    }
    val mainLightNode = rememberMainLightNode(engine) {
        intensity = 28_000f
        lightDirection = Direction(-0.32f, -0.78f, -0.54f)
    }
    val fillLightNode = rememberFillLightNode(engine) {
        intensity = 11_000f
        lightDirection = Direction(-0.22f, -0.45f, -0.86f)
    }
    val cameraNode = rememberCameraNode(engine) {
        focalLength = focalLengthForFov(45f)
        position = STATUS_EYE
        lookAt(STATUS_TARGET)
    }

    var orbitYaw by remember { mutableFloatStateOf(home.yaw) }
    var orbitPitch by remember { mutableFloatStateOf(home.pitch) }
    var orbitRadius by remember { mutableFloatStateOf(home.radius) }
    var camTarget by remember { mutableStateOf(STATUS_TARGET) }
    var fov by remember { mutableFloatStateOf(45f) }
    var modelYaw by remember { mutableFloatStateOf(40f) }
    var poseJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    fun goal(): OrbitGoal = when (pose) {
        Leaf3DPose.Status -> OrbitGoal(
            yaw = home.yaw,
            pitch = home.pitch,
            radius = home.radius,
            target = STATUS_TARGET,
            fov = 45f,
            modelYaw = if (state.isReverse) 220f else 40f
        )
        Leaf3DPose.TopDown -> OrbitGoal(
            yaw = 0f,
            pitch = 1.55f,
            radius = 3.8f,
            target = Position(0f, 0f, 0f),
            fov = 26f,
            modelYaw = 180f
        )
    }

    fun applyCamera() {
        cameraNode.focalLength = focalLengthForFov(fov)
        cameraNode.position = eyePosition(orbitYaw, orbitPitch, orbitRadius, camTarget)
        cameraNode.lookAt(camTarget)
        modelNodeRef?.rotation = Rotation(x = 0f, y = modelYaw, z = 0f)
        renderInvalidator.requestRender()
    }

    fun cancelPoseTween() {
        poseJob?.cancel()
        poseJob = null
    }

    // Pose / reverse change: tween from wherever the user left the camera.
    // A finger cancels this, same as iOS dropping the "camera" tween.
    LaunchedEffect(pose, state.isReverse) {
        val y0 = orbitYaw
        val p0 = orbitPitch
        val r0 = orbitRadius
        val t0 = camTarget
        val f0 = fov
        val m0 = modelYaw
        val g = goal()
        val anim = Animatable(0f)
        poseJob = coroutineContext[Job]
        try {
            anim.animateTo(1f, tween(600, easing = FastOutSlowInEasing)) {
                val t = value
                orbitYaw = lerp(y0, g.yaw, t)
                orbitPitch = lerp(p0, g.pitch, t)
                orbitRadius = lerp(r0, g.radius, t)
                camTarget = lerpPos(t0, g.target, t)
                fov = lerp(f0, g.fov, t)
                modelYaw = lerp(m0, g.modelYaw, t)
                applyCamera()
            }
        } finally {
            if (poseJob === coroutineContext[Job]) poseJob = null
        }
    }

    fun tweenBackToPose() {
        cancelPoseTween()
        val y0 = orbitYaw
        val p0 = orbitPitch
        val r0 = orbitRadius
        val t0 = camTarget
        val f0 = fov
        val g = goal()
        poseJob = scope.launch {
            val anim = Animatable(0f)
            anim.animateTo(1f, tween(400, easing = FastOutSlowInEasing)) {
                val t = value
                orbitYaw = lerp(y0, g.yaw, t)
                orbitPitch = lerp(p0, g.pitch, t)
                orbitRadius = lerp(r0, g.radius, t)
                camTarget = lerpPos(t0, g.target, t)
                fov = lerp(f0, g.fov, t)
                applyCamera()
            }
        }
    }

    LaunchedEffect(view) {
        view.antiAliasing = FilamentView.AntiAliasing.FXAA
        renderInvalidator.requestRender()
    }

    var turnSignalIntensity by remember { mutableFloatStateOf(0f) }
    var lastPlayedTriggerId by remember { mutableLongStateOf(0L) }
    val turnSignalActive = turnSignalIntensity > 0.01f

    LaunchedEffect(
        rig,
        state.carColor,
        state.lightsActive,
        turnSignalActive,
        state.isMoving,
        state.isCharging,
        state.isQuickCharging,
        state.isChargingInterrupted,
        state.isPluggedIn,
        state.isChargeDoorOpen,
        state.isClimateOn,
        state.isChargeTimerActive
    ) {
        val currentRig = rig ?: return@LaunchedEffect
        applyZe1PaintMaterials(currentRig, state.carColor)
        val lightsActive = state.lightsActive
        val dashLedActive = state.isCharging || state.isQuickCharging ||
                state.isClimateOn || state.isChargeTimerActive || state.isChargeDoorOpen
        environment.indirectLight?.intensity = if (lightsActive) 11_000f else 14_500f
        mainLightNode.intensity = if (lightsActive) 20_000f else 28_000f
        fillLightNode.intensity = if (lightsActive) 8_500f else 11_000f
        view.bloomOptions = view.bloomOptions.apply {
            enabled = true
            blendMode = FilamentView.BloomOptions.BlendMode.ADD
            quality = FilamentView.QualityLevel.MEDIUM
            levels = 5
            resolution = 480
            threshold = true
            highlight = 140.0f
            strength = when {
                turnSignalActive -> maxOf(
                    when {
                        lightsActive -> 0.30f
                        dashLedActive -> 0.34f
                        else -> 0.08f
                    },
                    0.38f
                )
                lightsActive -> 0.30f
                dashLedActive -> 0.34f
                else -> 0.08f
            }
        }
        applyLampMaterials(currentRig, lightsActive, isZe0)
        val cableColor = when {
            state.isChargingInterrupted -> floatArrayOf(0.86f, 0.14f, 0.12f, 1.0f)
            state.isCharging || state.isQuickCharging -> floatArrayOf(0.10f, 0.66f, 0.22f, 1.0f)
            else -> floatArrayOf(0.12f, 0.44f, 0.88f, 1.0f)
        }
        currentRig.acCableMats.forEach { it.setBaseColorRgba(cableColor) }
        currentRig.bayLedMats.forEach {
            when {
                !state.isChargeDoorOpen -> it.setEmissiveHdr(0f, 0f, 0f, 1.0f)
                state.isChargingInterrupted -> it.setEmissiveHdr(0.95f, 0.12f, 0.08f, 14.0f)
                state.isCharging || state.isQuickCharging -> it.setEmissiveHdr(0.10f, 1.0f, 0.28f, 14.0f)
                else -> it.setEmissiveHdr(0.12f, 0.46f, 1.0f, 14.0f)
            }
        }
        renderInvalidator.requestRender()
    }

    val dashLedStates = resolveDashLedStates(
        isCharging = state.isCharging,
        isQuickCharging = state.isQuickCharging,
        batterySocPercent = state.batterySocPercent,
        isClimateOn = state.isClimateOn,
        isChargeTimerActive = state.isChargeTimerActive
    )
    var blinkOn by remember { mutableStateOf(true) }
    LaunchedEffect(rig, dashLedStates.anyBlinking) {
        if (!dashLedStates.anyBlinking) blinkOn = false
        else while (true) {
            blinkOn = true
            delay(1000L)
            blinkOn = false
            delay(1000L)
        }
    }
    LaunchedEffect(rig, dashLedStates, blinkOn) {
        val currentRig = rig ?: return@LaunchedEffect
        val led1Lit = dashLedStates.led1On || (dashLedStates.led1Blink && blinkOn)
        val led2Lit = dashLedStates.led2On || (dashLedStates.led2Blink && blinkOn)
        val led3Lit = dashLedStates.led3On || (dashLedStates.led3Blink && blinkOn)
        currentRig.dashLed1Mats.forEach { it.setDashLedLit(led1Lit) }
        currentRig.dashLed2Mats.forEach { it.setDashLedLit(led2Lit) }
        currentRig.dashLed3Mats.forEach { it.setDashLedLit(led3Lit) }
        renderInvalidator.requestRender()
    }

    LaunchedEffect(rig, host.turnSignalTrigger) {
        val currentRig = rig ?: return@LaunchedEffect
        val trigger = host.turnSignalTrigger ?: return@LaunchedEffect
        if (trigger.id == lastPlayedTriggerId) return@LaunchedEffect
        lastPlayedTriggerId = trigger.id
        val anim = Animatable(0f)
        try {
            repeat(trigger.pattern.flashCount) { idx ->
                anim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = trigger.pattern.riseMs,
                        easing = LinearEasing
                    )
                ) {
                    turnSignalIntensity = value
                    applyTurnSignalMaterials(currentRig, value, isZe0)
                    renderInvalidator.requestRender()
                }
                delay(trigger.pattern.onHoldMs)
                anim.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = trigger.pattern.fallMs,
                        easing = FastOutSlowInEasing
                    )
                ) {
                    turnSignalIntensity = value
                    applyTurnSignalMaterials(currentRig, value, isZe0)
                    renderInvalidator.requestRender()
                }
                if (idx < trigger.pattern.flashCount - 1 && trigger.pattern.gapMs > 0L) {
                    delay(trigger.pattern.gapMs)
                }
            }
        } finally {
            turnSignalIntensity = 0f
            applyTurnSignalMaterials(currentRig, 0f, isZe0)
            renderInvalidator.requestRender()
            if (host.turnSignalTrigger?.id == trigger.id) {
                host.turnSignalTrigger = null
            }
        }
    }

    val chargeAnim = remember { Animatable(0f) }
    LaunchedEffect(rig, state.isChargeDoorOpen, state.isQuickCharging) {
        val currentRig = rig ?: return@LaunchedEffect
        fun applySequence(seq: Float) {
            val doorFraction = (seq / 0.45f).coerceIn(0f, 1f)
            currentRig.doorNode?.rotation = Rotation(x = -doorFraction * 78f, y = 0f, z = 0f)
            val plugFraction = ((seq - 0.35f) / 0.65f).coerceIn(0f, 1f)
            val plugVisible = state.isChargeDoorOpen && plugFraction > 0.02f
            val pullOut = 1f - plugFraction
            val dy = 0.16f * pullOut
            val dz = 0.17f * pullOut
            currentRig.plugAcNode?.let {
                it.isVisible = plugVisible && !state.isQuickCharging
                it.position = Position(
                    x = currentRig.plugAcRestPos.x,
                    y = currentRig.plugAcRestPos.y + dy,
                    z = currentRig.plugAcRestPos.z + dz
                )
            }
            currentRig.plugDcNode?.let {
                it.isVisible = plugVisible && state.isQuickCharging
                it.position = Position(
                    x = currentRig.plugDcRestPos.x,
                    y = currentRig.plugDcRestPos.y + dy,
                    z = currentRig.plugDcRestPos.z + dz
                )
            }
            renderInvalidator.requestRender()
        }
        applySequence(chargeAnim.value)
        chargeAnim.animateTo(
            targetValue = if (state.isChargeDoorOpen) 1f else 0f,
            animationSpec = tween(durationMillis = 1000, easing = FastOutSlowInEasing)
        ) { applySequence(value) }
    }

    val wheel = remember { WheelState() }
    var wheelsSpinning by remember { mutableStateOf(false) }
    LaunchedEffect(state.isMoving) {
        wheel.lastTickNanos = 0L
        if (state.isMoving) wheelsSpinning = true
    }
    val wheelAnimActive = rig != null && wheelsSpinning

    Box(Modifier.fillMaxSize()) {
        SceneView(
            modifier = Modifier.fillMaxSize(),
            engine = engine,
            view = view,
            modelLoader = modelLoader,
            environmentLoader = environmentLoader,
            renderInvalidator = renderInvalidator,
            surfaceType = SurfaceType.TextureSurface,
            isOpaque = false,
            autoCenterContent = true,
            autoFitContent = false,
            // CarSlot decides. true here would steal vertical pull-to-refresh again.
            disallowParentIntercept = false,
            environment = environment,
            mainLightNode = mainLightNode,
            fillLightNode = fillLightNode,
            cameraNode = cameraNode,
            cameraManipulator = null,
            onGestureListener = rememberOnGestureListener(
                onScroll = { _, _, _, distance: Float2 ->
                    if (!interactionEnabled) return@rememberOnGestureListener
                    cancelPoseTween()
                    // distance is last-minus-current, so this matches iOS orbitYaw -= translation.x
                    orbitYaw += distance.x * 0.008f
                    orbitPitch = (orbitPitch - distance.y * 0.008f).coerceIn(-0.2f, 1.4f)
                    applyCamera()
                },
                onScale = { detector: ScaleGestureDetector, _, _ ->
                    if (!interactionEnabled) return@rememberOnGestureListener
                    cancelPoseTween()
                    orbitRadius = (orbitRadius / detector.scaleFactor).coerceIn(0.5f, 3f)
                    applyCamera()
                },
                onDoubleTap = { _, _ ->
                    if (!interactionEnabled) return@rememberOnGestureListener
                    tweenBackToPose()
                }
            ),
            onAnimationFrame = if (wheelAnimActive) {
                { frameTimeNanos ->
                    val dt = if (wheel.lastTickNanos == 0L) 0f
                    else ((frameTimeNanos - wheel.lastTickNanos) / 1_000_000_000.0)
                        .toFloat().coerceIn(0f, 0.05f)
                    wheel.lastTickNanos = frameTimeNanos
                    val targetSpeed = when {
                        !state.isMoving -> 0f
                        state.isReverse -> -480f
                        else -> 540f
                    }
                    val maxDelta = 960f * dt
                    val diff = targetSpeed - wheel.speedDegPerSec
                    wheel.speedDegPerSec = when {
                        abs(diff) <= maxDelta -> targetSpeed
                        diff > 0f -> wheel.speedDegPerSec + maxDelta
                        else -> wheel.speedDegPerSec - maxDelta
                    }
                    if (abs(wheel.speedDegPerSec) > 0.1f && dt > 0f) {
                        wheel.angleDeg = (wheel.angleDeg + wheel.speedDegPerSec * dt) % 360f
                        val rot = Rotation(x = wheel.angleDeg, y = 0f, z = 0f)
                        rig?.wheelNodes?.forEach { it.rotation = rot }
                    }
                    if (!state.isMoving && abs(wheel.speedDegPerSec) < 0.5f) {
                        wheel.speedDegPerSec = 0f
                        wheelsSpinning = false
                    }
                }
            } else null
        ) {
            val lampActiveForRim = state.lightsActive
            LightNode(
                type = LightManager.Type.DIRECTIONAL,
                intensity = if (lampActiveForRim) 7_500f else 10_000f,
                color = Color(0.96f, 0.98f, 1.0f, 1.0f),
                direction = Direction(0.18f, -0.22f, -0.95f)
            )
            LightNode(
                type = LightManager.Type.DIRECTIONAL,
                intensity = if (lampActiveForRim) 4_200f else 5_500f,
                color = Color(0.92f, 0.95f, 1.0f, 1.0f),
                direction = Direction(0.70f, -0.25f, -0.65f)
            )
            modelInstance?.let { instance ->
                ModelNode(
                    modelInstance = instance,
                    autoAnimate = false,
                    scaleToUnits = 1.25f,
                    centerOrigin = Position(0f, 0f, 0f),
                    rotation = Rotation(x = 0f, y = modelYaw, z = 0f),
                    apply = {
                        val handles = extractRigHandles(this)
                        handles.plugAcNode?.isVisible = false
                        handles.plugDcNode?.isVisible = false
                        rig = handles
                        modelNodeRef = this
                        applyCamera()
                    }
                ) {
                    if (state.lightsActive) {
                        HeadlightSpots(isZe0)
                    }
                    TurnSignalSpots(isZe0, turnSignalIntensity)
                }
            }
        }

        AnimatedVisibility(
            visible = rig == null,
            modifier = Modifier.align(Alignment.Center),
            exit = fadeOut()
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@Composable
private fun io.github.sceneview.SceneScope.HeadlightSpots(isZe0: Boolean) {
    LightNode(
        type = LightManager.Type.SPOT,
        intensity = 16_000f,
        position = if (isZe0) Position(x = -0.66f, y = 0.85f, z = 1.75f)
        else Position(x = -0.68f, y = 0.72f, z = 1.98f),
        direction = Direction(x = 0.16f, y = -0.45f, z = 0.88f),
        color = Color(0.88f, 0.95f, 1.0f, 1.0f),
        apply = { falloff(0.48f); spotLightCone(0.45f, 1.15f) }
    )
    LightNode(
        type = LightManager.Type.SPOT,
        intensity = 16_000f,
        position = if (isZe0) Position(x = 0.66f, y = 0.85f, z = 1.75f)
        else Position(x = 0.68f, y = 0.72f, z = 1.98f),
        direction = Direction(x = -0.16f, y = -0.45f, z = 0.88f),
        color = Color(0.88f, 0.95f, 1.0f, 1.0f),
        apply = { falloff(0.48f); spotLightCone(0.45f, 1.15f) }
    )
    LightNode(
        type = LightManager.Type.SPOT,
        intensity = 11_000f,
        position = if (isZe0) Position(x = -0.73f, y = 0.40f, z = 1.96f)
        else Position(x = -0.72f, y = 0.37f, z = 1.94f),
        direction = Direction(x = -0.08f, y = -0.35f, z = 0.93f),
        color = Color(1.0f, 0.74f, 0.34f, 1.0f),
        apply = { falloff(0.35f); spotLightCone(0.45f, 1.15f) }
    )
    LightNode(
        type = LightManager.Type.SPOT,
        intensity = 11_000f,
        position = if (isZe0) Position(x = 0.73f, y = 0.40f, z = 1.96f)
        else Position(x = 0.72f, y = 0.37f, z = 1.94f),
        direction = Direction(x = 0.08f, y = -0.35f, z = 0.93f),
        color = Color(1.0f, 0.74f, 0.34f, 1.0f),
        apply = { falloff(0.35f); spotLightCone(0.45f, 1.15f) }
    )
    LightNode(
        type = LightManager.Type.SPOT,
        intensity = 12_000f,
        position = if (isZe0) Position(x = -0.68f, y = 1.16f, z = -1.72f)
        else Position(x = -0.78f, y = 1.02f, z = -1.96f),
        direction = Direction(x = -0.12f, y = -0.62f, z = -0.77f),
        color = Color(1.0f, 0.045f, 0.008f, 1.0f),
        apply = { falloff(0.38f); spotLightCone(0.40f, 1.05f) }
    )
    LightNode(
        type = LightManager.Type.SPOT,
        intensity = 12_000f,
        position = if (isZe0) Position(x = 0.68f, y = 1.16f, z = -1.72f)
        else Position(x = 0.78f, y = 1.02f, z = -1.96f),
        direction = Direction(x = 0.12f, y = -0.62f, z = -0.77f),
        color = Color(1.0f, 0.045f, 0.008f, 1.0f),
        apply = { falloff(0.38f); spotLightCone(0.40f, 1.05f) }
    )
}

@Composable
private fun io.github.sceneview.SceneScope.TurnSignalSpots(isZe0: Boolean, intensity: Float) {
    val t = if (intensity > 0.01f) intensity.coerceIn(0f, 1f) else 0f
    val amber = Color(1.0f, 0.44f, 0.02f, 1.0f)
    val frontSpotIntensity = (if (isZe0) 1_800f else 9_500f) * t
    val sideIntensity = (if (isZe0) 650f else 3_800f) * t
    val rearSpotIntensity = (if (isZe0) 4_500f else 12_000f) * t
    LightNode(
        type = LightManager.Type.SPOT,
        intensity = frontSpotIntensity,
        position = if (isZe0) Position(x = 0.70f, y = 0.94f, z = 1.65f)
        else Position(x = 0.48f, y = 0.72f, z = 2.02f),
        direction = if (isZe0) Direction(x = 0.22f, y = 0.05f, z = 0.97f)
        else Direction(x = -0.10f, y = -0.35f, z = 0.93f),
        color = amber,
        apply = {
            falloff(if (isZe0) 0.22f else 0.36f)
            spotLightCone(if (isZe0) 0.35f else 0.45f, if (isZe0) 0.85f else 1.15f)
        }
    )
    LightNode(
        type = LightManager.Type.SPOT,
        intensity = frontSpotIntensity,
        position = if (isZe0) Position(x = -0.70f, y = 0.94f, z = 1.65f)
        else Position(x = -0.48f, y = 0.72f, z = 2.02f),
        direction = if (isZe0) Direction(x = -0.22f, y = 0.05f, z = 0.97f)
        else Direction(x = 0.10f, y = -0.35f, z = 0.93f),
        color = amber,
        apply = {
            falloff(if (isZe0) 0.22f else 0.36f)
            spotLightCone(if (isZe0) 0.35f else 0.45f, if (isZe0) 0.85f else 1.15f)
        }
    )
    LightNode(
        type = LightManager.Type.POINT,
        intensity = sideIntensity,
        position = if (isZe0) Position(x = 0.95f, y = 0.80f, z = 0.92f)
        else Position(x = 1.04f, y = 1.10f, z = 0.62f),
        color = amber,
        apply = { falloff(if (isZe0) 0.14f else 0.26f) }
    )
    LightNode(
        type = LightManager.Type.POINT,
        intensity = sideIntensity,
        position = if (isZe0) Position(x = -0.95f, y = 0.80f, z = 0.92f)
        else Position(x = -1.04f, y = 1.10f, z = 0.62f),
        color = amber,
        apply = { falloff(if (isZe0) 0.14f else 0.26f) }
    )
    LightNode(
        type = LightManager.Type.SPOT,
        intensity = rearSpotIntensity,
        position = if (isZe0) Position(x = 0.70f, y = 0.94f, z = -2.02f)
        else Position(x = 0.78f, y = 1.01f, z = -2.02f),
        direction = if (isZe0) Direction(x = 0.24f, y = -0.28f, z = -0.93f)
        else Direction(x = 0.28f, y = -0.25f, z = -0.93f),
        color = amber,
        apply = { falloff(0.42f); spotLightCone(0.48f, 1.20f) }
    )
    LightNode(
        type = LightManager.Type.SPOT,
        intensity = rearSpotIntensity,
        position = if (isZe0) Position(x = -0.70f, y = 0.94f, z = -2.02f)
        else Position(x = -0.78f, y = 1.01f, z = -2.02f),
        direction = if (isZe0) Direction(x = -0.24f, y = -0.28f, z = -0.93f)
        else Direction(x = -0.28f, y = -0.25f, z = -0.93f),
        color = amber,
        apply = { falloff(0.42f); spotLightCone(0.48f, 1.20f) }
    )
}

private fun lerpRgba(a: FloatArray, b: FloatArray, t: Float): FloatArray = floatArrayOf(
    lerp(a[0], b[0], t),
    lerp(a[1], b[1], t),
    lerp(a[2], b[2], t),
    lerp(a[3], b[3], t)
)

private fun applyTurnSignalMaterials(rig: Ze1RigHandles, intensity: Float, isZe0: Boolean) {
    val t = intensity.coerceIn(0f, 1f)
    val amberRest = if (isZe0) floatArrayOf(0.88f, 0.32f, 0.020f, 1f)
    else floatArrayOf(0.84f, 0.34f, 0.025f, 1f)
    val amberLit = floatArrayOf(1f, 0.58f, 0.05f, 1f)
    val amberBase = lerpRgba(amberRest, amberLit, t)
    rig.turnSignalAmberMats.forEach {
        it.setBaseColorRgba(amberBase)
        if (t > 0.001f) it.setEmissiveHdr(1f, 0.40f, 0.015f, 42f * t)
        else it.setEmissiveHdr(0f, 0f, 0f, 1f)
    }

    val chromeRest = floatArrayOf(0.94f, 0.96f, 0.98f, 1f)
    val chromeLit = floatArrayOf(1f, 0.56f, 0.04f, 1f)
    val chromeBase = lerpRgba(chromeRest, chromeLit, t)
    rig.turnSignalChromeMats.forEach {
        it.setBaseColorRgba(chromeBase)
        if (t > 0.001f) it.setEmissiveHdr(1f, 0.40f, 0.015f, 34f * t)
        else it.setEmissiveHdr(0f, 0f, 0f, 1f)
    }

    val lensRest = floatArrayOf(0.85f, 0.90f, 0.96f, 0.06f)
    val lensLit = floatArrayOf(1f, 0.52f, 0.04f, 0.85f)
    val lensBase = lerpRgba(lensRest, lensLit, t)
    rig.turnSignalLensMats.forEach {
        it.setBaseColorRgba(lensBase)
        if (t > 0.001f) it.setEmissiveHdr(1f, 0.40f, 0.015f, 34f * t)
        else it.setEmissiveHdr(0f, 0f, 0f, 1f)
    }

    val rearLensRest = floatArrayOf(0.90f, 0.93f, 0.96f, 0.22f)
    val rearLensLit = floatArrayOf(1f, 0.50f, 0.03f, 0.80f)
    val rearLensBase = lerpRgba(rearLensRest, rearLensLit, t)
    rig.turnSignalRearLensMats.forEach {
        it.setBaseColorRgba(rearLensBase)
        if (t > 0.001f) it.setEmissiveHdr(1f, 0.40f, 0.015f, 30f * t)
        else it.setEmissiveHdr(0f, 0f, 0f, 1f)
    }
}

private fun applyLampMaterials(rig: Ze1RigHandles, lightsActive: Boolean, isZe0: Boolean) {
    rig.headlightLedMats.forEach {
        if (lightsActive) {
            it.setBaseColorRgba(floatArrayOf(1f, 1f, 1f, 1f))
            it.setEmissiveHdr(0.91f, 0.96f, 1f, 24f)
        } else {
            it.setBaseColorRgba(floatArrayOf(0.18f, 0.22f, 0.28f, 1f))
            it.setEmissiveHdr(0f, 0f, 0f, 1f)
        }
    }
    rig.headlightDrlMats.forEach {
        if (lightsActive) {
            if (isZe0) {
                it.setBaseColorRgba(floatArrayOf(0.55f, 0.86f, 1f, 1f))
                it.setEmissiveHdr(0.45f, 0.82f, 1f, 6f)
            } else {
                it.setBaseColorRgba(floatArrayOf(0.84f, 0.90f, 0.96f, 1f))
                it.setEmissiveHdr(0.84f, 0.92f, 1f, 4.5f)
            }
        } else {
            val base = if (isZe0) floatArrayOf(0.22f, 0.56f, 0.94f, 1f)
            else floatArrayOf(0.62f, 0.66f, 0.72f, 1f)
            it.setBaseColorRgba(base)
            it.setEmissiveHdr(0f, 0f, 0f, 1f)
        }
    }
    rig.headlightScatterMats.forEach {
        it.setBaseColorRgba(
            if (lightsActive) floatArrayOf(0.84f, 0.88f, 0.92f, 1f)
            else floatArrayOf(0.88f, 0.91f, 0.94f, 1f)
        )
        it.setEmissiveHdr(0f, 0f, 0f, 1f)
    }
    rig.foglightLedMats.forEach {
        if (lightsActive) {
            it.setBaseColorRgba(floatArrayOf(1f, 0.88f, 0.62f, 1f))
            it.setEmissiveHdr(1f, 0.78f, 0.40f, 17f)
        } else {
            it.setBaseColorRgba(floatArrayOf(0.90f, 0.92f, 0.95f, 1f))
            it.setEmissiveHdr(0f, 0f, 0f, 1f)
        }
    }
    rig.headlightGlassMats.forEach {
        it.setBaseColorRgba(floatArrayOf(0.85f, 0.90f, 0.96f, 0.04f))
        it.setEmissiveHdr(0f, 0f, 0f, 1f)
    }
    rig.taillightLedMats.forEach {
        if (lightsActive) {
            it.setBaseColorRgba(floatArrayOf(1f, 0.06f, 0.015f, 1f))
            it.setEmissiveHdr(1f, 0.055f, 0.008f, 18f)
        } else {
            it.setBaseColorRgba(floatArrayOf(0.58f, 0.024f, 0.028f, 1f))
            it.setEmissiveHdr(0f, 0f, 0f, 1f)
        }
    }
    rig.taillightGlowMats.forEach {
        if (lightsActive) {
            it.setBaseColorRgba(floatArrayOf(0.95f, 0.035f, 0.015f, 0.30f))
            it.setEmissiveHdr(1f, 0.032f, 0.005f, 4.8f)
        } else {
            it.setBaseColorRgba(floatArrayOf(0.62f, 0.022f, 0.028f, 0.36f))
            it.setEmissiveHdr(0f, 0f, 0f, 1f)
        }
    }
    rig.taillightRedLensMats.forEach {
        it.setBaseColorRgba(
            if (lightsActive) floatArrayOf(0.76f, 0.014f, 0.014f, 0.24f)
            else floatArrayOf(0.65f, 0.014f, 0.018f, 0.44f)
        )
        it.setEmissiveHdr(0f, 0f, 0f, 1f)
    }
    rig.taillightGlassMats.forEach {
        it.setBaseColorRgba(floatArrayOf(0.92f, 0.95f, 0.98f, 0.05f))
        it.setEmissiveHdr(0f, 0f, 0f, 1f)
    }
}

private data class Ze1PaintSpec(
    val body: FloatArray,
    val roofAndMirrors: FloatArray,
    val isTwoToneBlackRoof: Boolean,
    val metallic: Float,
    val roughness: Float,
    val clearcoat: Float,
    val clearcoatRoughness: Float
)

private val GLOSS_BLACK = floatArrayOf(0.018f, 0.020f, 0.025f, 1.0f)

private fun resolveZe1Paint(carColor: String?): Ze1PaintSpec {
    return when (carColor?.lowercase()?.trim()) {
        "l2_pearlwhite" -> Ze1PaintSpec(floatArrayOf(0.90f, 0.92f, 0.94f, 1f), GLOSS_BLACK, true, 0.28f, 0.72f, 0.64f, 0.10f)
        "l2_vividblue" -> Ze1PaintSpec(floatArrayOf(0.045f, 0.29f, 0.72f, 1f), GLOSS_BLACK, true, 0.86f, 0.94f, 0.58f, 0.11f)
        "l2_gunmetallic" -> floatArrayOf(0.21f, 0.235f, 0.275f, 1f).let { Ze1PaintSpec(it, it, false, 0.88f, 0.96f, 0.56f, 0.11f) }
        "l2_jadefrostmetallic" -> floatArrayOf(0.45f, 0.52f, 0.42f, 1f).let { Ze1PaintSpec(it, it, false, 0.84f, 0.95f, 0.56f, 0.11f) }
        "l2_superblack" -> Ze1PaintSpec(floatArrayOf(0.025f, 0.028f, 0.034f, 1f), GLOSS_BLACK, true, 0.48f, 0.82f, 0.70f, 0.08f)
        "l_coulisred" -> floatArrayOf(0.360f, 0.024f, 0.032f, 1f).let { Ze1PaintSpec(it, it, false, 0.72f, 0.88f, 0.62f, 0.09f) }
        "l_deepblue" -> floatArrayOf(0.035f, 0.145f, 0.440f, 1f).let { Ze1PaintSpec(it, it, false, 0.80f, 0.90f, 0.60f, 0.10f) }
        "l_forgedbronze" -> floatArrayOf(0.215f, 0.140f, 0.105f, 1f).let { Ze1PaintSpec(it, it, false, 0.78f, 0.90f, 0.60f, 0.10f) }
        "l_gunmetallic" -> floatArrayOf(0.210f, 0.235f, 0.275f, 1f).let { Ze1PaintSpec(it, it, false, 0.88f, 0.96f, 0.58f, 0.10f) }
        "l_pearlwhite" -> floatArrayOf(0.880f, 0.900f, 0.900f, 1f).let { Ze1PaintSpec(it, it, false, 0.26f, 0.72f, 0.64f, 0.10f) }
        "l_planetblue" -> floatArrayOf(0.080f, 0.340f, 0.560f, 1f).let { Ze1PaintSpec(it, it, false, 0.68f, 0.86f, 0.60f, 0.10f) }
        "l_superblack" -> floatArrayOf(0.024f, 0.026f, 0.032f, 1f).let { Ze1PaintSpec(it, it, false, 0.50f, 0.82f, 0.70f, 0.08f) }
        else -> Ze1PaintSpec(floatArrayOf(0.90f, 0.92f, 0.94f, 1f), GLOSS_BLACK, true, 0.28f, 0.72f, 0.64f, 0.10f)
    }
}

private fun MaterialInstance.setBaseColorRgba(rgba: FloatArray) {
    try { setParameter("baseColorFactor", rgba[0], rgba[1], rgba[2], rgba[3]) } catch (_: Exception) {}
}

private fun MaterialInstance.setFloatParam(name: String, value: Float) {
    try { if (materialOrNull?.hasParameter(name) == true) setParameter(name, value) } catch (_: Exception) {}
}

private fun MaterialInstance.setEmissiveHdr(r: Float, g: Float, b: Float, strength: Float = 1f) {
    try {
        val mat = materialOrNull
        val param = mat?.parameters?.firstOrNull { it.name == "emissiveFactor" }
        when (param?.type) {
            Material.ParameterType.FLOAT3 -> setParameter("emissiveFactor", r, g, b)
            Material.ParameterType.FLOAT4 -> setParameter("emissiveFactor", r, g, b, 1f)
            else -> setParameter("emissiveFactor", r, g, b)
        }
        if (mat?.hasParameter("emissiveStrength") == true) setParameter("emissiveStrength", strength)
    } catch (_: Exception) {}
}

private data class Ze1RigHandles(
    val doorNode: Node?,
    val plugAcNode: Node?,
    val plugDcNode: Node?,
    val plugAcRestPos: Position,
    val plugDcRestPos: Position,
    val wheelNodes: List<Node>,
    val carPaintMats: List<MaterialInstance>,
    val roofAndMirrorMats: List<MaterialInstance>,
    val headlightLedMats: List<MaterialInstance>,
    val headlightDrlMats: List<MaterialInstance>,
    val headlightScatterMats: List<MaterialInstance>,
    val foglightLedMats: List<MaterialInstance>,
    val headlightGlassMats: List<MaterialInstance>,
    val taillightLedMats: List<MaterialInstance>,
    val taillightGlowMats: List<MaterialInstance>,
    val taillightRedLensMats: List<MaterialInstance>,
    val taillightGlassMats: List<MaterialInstance>,
    val acCableMats: List<MaterialInstance>,
    val bayLedMats: List<MaterialInstance>,
    val dashLed1Mats: List<MaterialInstance>,
    val dashLed2Mats: List<MaterialInstance>,
    val dashLed3Mats: List<MaterialInstance>,
    val turnSignalAmberMats: List<MaterialInstance>,
    val turnSignalChromeMats: List<MaterialInstance>,
    val turnSignalLensMats: List<MaterialInstance>,
    val turnSignalRearLensMats: List<MaterialInstance>
)

private data class DashLedStates(
    val led1On: Boolean = false,
    val led1Blink: Boolean = false,
    val led2On: Boolean = false,
    val led2Blink: Boolean = false,
    val led3On: Boolean = false,
    val led3Blink: Boolean = false
) {
    val anyBlinking: Boolean get() = led1Blink || led2Blink || led3Blink
}

private class WheelState {
    var angleDeg = 0f
    var speedDegPerSec = 0f
    var lastTickNanos = 0L
}

private fun resolveDashLedStates(
    isCharging: Boolean,
    isQuickCharging: Boolean,
    batterySocPercent: Float,
    isClimateOn: Boolean,
    isChargeTimerActive: Boolean
): DashLedStates = when {
    isCharging || isQuickCharging -> {
        val soc = batterySocPercent.coerceIn(0f, 100f)
        when {
            soc < 33.34f -> DashLedStates(led1Blink = true)
            soc < 66.67f -> DashLedStates(led1On = true, led2Blink = true)
            else -> DashLedStates(led1On = true, led2On = true, led3Blink = true)
        }
    }
    isClimateOn || isChargeTimerActive -> DashLedStates(led3Blink = true)
    else -> DashLedStates()
}

private fun MaterialInstance.setDashLedLit(lit: Boolean) {
    if (lit) {
        setBaseColorRgba(floatArrayOf(0.35f, 0.90f, 1.0f, 1.0f))
        setEmissiveHdr(0.06f, 0.72f, 1.0f, 80.0f)
    } else {
        setBaseColorRgba(floatArrayOf(0.30f, 0.33f, 0.38f, 1.0f))
        setEmissiveHdr(0f, 0f, 0f, 1.0f)
    }
}

private fun Node?.syncFromTransformManager(): Node? = this?.apply { transform = transform }

private fun extractRigHandles(modelNode: ModelNode): Ze1RigHandles {
    val nodeByName = modelNode.nodes.associateBy { it.name }
    val allMats = modelNode.renderableNodes.flatMap { rn ->
        (0 until rn.primitiveCount).map { idx -> rn.getMaterialInstanceAt(idx) }
    }
    fun matsNamed(vararg names: String): List<MaterialInstance> {
        val target = names.toSet()
        return allMats.filter { it.name in target }
    }
    val door = nodeByName["ChargePortDoor"].syncFromTransformManager()
    val plugAc = nodeByName["ChargePlugAC"].syncFromTransformManager()
    val plugDc = nodeByName["ChargePlugDC"].syncFromTransformManager()
    val wheels = listOfNotNull(
        nodeByName["Wheel_FL"].syncFromTransformManager(),
        nodeByName["Wheel_FR"].syncFromTransformManager(),
        nodeByName["Wheel_RL"].syncFromTransformManager(),
        nodeByName["Wheel_RR"].syncFromTransformManager()
    )
    return Ze1RigHandles(
        doorNode = door,
        plugAcNode = plugAc,
        plugDcNode = plugDc,
        plugAcRestPos = plugAc?.position ?: Position(),
        plugDcRestPos = plugDc?.position ?: Position(),
        wheelNodes = wheels,
        carPaintMats = matsNamed("CarPaint"),
        roofAndMirrorMats = matsNamed("CarPaint_Color_2", "CarPaint_Mirror_Map_C"),
        headlightLedMats = matsNamed("Headlight_LED"),
        headlightDrlMats = matsNamed("Headlight_DRL"),
        headlightScatterMats = matsNamed("Headlight_Scatter"),
        foglightLedMats = matsNamed("Foglight_LED"),
        headlightGlassMats = matsNamed("Headlight_Glass"),
        taillightLedMats = matsNamed("Taillight_LED"),
        taillightGlowMats = matsNamed("Taillight_Glow"),
        taillightRedLensMats = matsNamed("Taillight_Red_Lens"),
        taillightGlassMats = matsNamed("Taillight_Glass"),
        acCableMats = matsNamed("ChargeCable_AC", "ChargeCable_DC"),
        bayLedMats = matsNamed("ChargeBay_LED"),
        dashLed1Mats = matsNamed("DashLED_1"),
        dashLed2Mats = matsNamed("DashLED_2"),
        dashLed3Mats = matsNamed("DashLED_3"),
        turnSignalAmberMats = matsNamed("TurnSignal_Amber"),
        turnSignalChromeMats = matsNamed("TurnSignal_Chrome"),
        turnSignalLensMats = matsNamed("TurnSignal_Lens"),
        turnSignalRearLensMats = matsNamed("TurnSignal_RearLens")
    )
}

private fun applyZe1PaintMaterials(rig: Ze1RigHandles, carColor: String?) {
    val paint = resolveZe1Paint(carColor)
    rig.carPaintMats.forEach {
        it.setBaseColorRgba(paint.body)
        it.setFloatParam("metallicFactor", paint.metallic)
        it.setFloatParam("roughnessFactor", paint.roughness)
        it.setFloatParam("clearCoatFactor", paint.clearcoat)
        it.setFloatParam("clearCoatRoughnessFactor", paint.clearcoatRoughness)
    }
    rig.roofAndMirrorMats.forEach {
        it.setBaseColorRgba(paint.roofAndMirrors)
        if (paint.isTwoToneBlackRoof) {
            it.setFloatParam("metallicFactor", 0.25f)
            it.setFloatParam("roughnessFactor", 0.42f)
            it.setFloatParam("clearCoatFactor", 0.88f)
            it.setFloatParam("clearCoatRoughnessFactor", 0.045f)
        } else {
            it.setFloatParam("metallicFactor", paint.metallic)
            it.setFloatParam("roughnessFactor", paint.roughness)
            it.setFloatParam("clearCoatFactor", paint.clearcoat)
            it.setFloatParam("clearCoatRoughnessFactor", paint.clearcoatRoughness)
        }
    }
}