package app.taiga.games.engine3d

import android.opengl.GLSurfaceView
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.hypot

/**
 * Interactive OpenGL ES 3.0 viewport for Pool 3D.
 * Supports:
 * - Single-finger drag to orbit/aim (or effortless ball-in-hand placement when tapping/dragging
 *   within 64dp of the projected cue ball, or anywhere on the table in PLACE mode)
 * - Two-finger pinch to zoom camera distance
 * - Zero stale closures via rememberUpdatedState
 */
@Composable
fun Pool3DGLView(
    scene: Pool3DSceneState,
    modifier: Modifier = Modifier,
    onOrbit: (dYaw: Float, dPitch: Float) -> Unit,
    onZoom: (scale: Float) -> Unit,
    onDragCueBall: (x: Double, y: Double) -> Unit,
    onDraggingCueChanged: (Boolean) -> Unit = {},
) {
    val renderer = remember { Pool3DGLRenderer() }
    renderer.scene = scene

    val curOnOrbit by rememberUpdatedState(onOrbit)
    val curOnZoom by rememberUpdatedState(onZoom)
    val curOnDragCueBall by rememberUpdatedState(onDragCueBall)
    val curOnDraggingCueChanged by rememberUpdatedState(onDraggingCueChanged)
    val grabRadiusPx = with(LocalDensity.current) { 64.dp.toPx() }

    val viewRef = remember { arrayOfNulls<GLSurfaceView>(1) }

    DisposableEffect(Unit) {
        viewRef[0]?.onResume()
        onDispose { viewRef[0]?.onPause() }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            object : GLSurfaceView(ctx) {
                private var lastX = 0f
                private var lastY = 0f
                private var lastSpan = 0f
                private var draggingCue = false

                private fun setDragging(v: Boolean) {
                    if (draggingCue != v) {
                        draggingCue = v
                        curOnDraggingCueChanged(v)
                    }
                }

                init {
                    setEGLContextClientVersion(3)
                    setEGLConfigChooser(8, 8, 8, 8, 24, 0)
                    setRenderer(renderer)
                    renderMode = RENDERMODE_CONTINUOUSLY
                }

                override fun onTouchEvent(ev: MotionEvent): Boolean {
                    val s = renderer.scene ?: return true
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            lastX = ev.x; lastY = ev.y
                            var grab = false
                            if (s.ballInHand) {
                                if (s.placeCueMode) {
                                    grab = true
                                    s.camera.intersectPlaneZ(ev.x, ev.y, width.toFloat(), height.toFloat(), s.ballR)?.let { hit ->
                                        curOnDragCueBall(hit.x.toDouble(), hit.y.toDouble())
                                    }
                                } else {
                                    val cue = s.balls.firstOrNull { it.id == 0 }
                                    val proj = cue?.let { s.camera.projectToScreen(Vec3(it.x, it.y, it.z), width.toFloat(), height.toFloat()) }
                                    if (proj != null && hypot(ev.x - proj.first, ev.y - proj.second) < grabRadiusPx) {
                                        grab = true
                                    }
                                }
                            }
                            setDragging(grab)
                            parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        MotionEvent.ACTION_POINTER_DOWN -> {
                            if (ev.pointerCount >= 2) {
                                setDragging(false)
                                lastSpan = hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1))
                            }
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (ev.pointerCount >= 2) {
                                val span = hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1))
                                if (lastSpan > 1f && span > 1f) {
                                    curOnZoom(lastSpan / span)
                                }
                                lastSpan = span
                            } else if (draggingCue && s.ballInHand) {
                                val hit = s.camera.intersectPlaneZ(ev.x, ev.y, width.toFloat(), height.toFloat(), s.ballR)
                                if (hit != null) {
                                    curOnDragCueBall(hit.x.toDouble(), hit.y.toDouble())
                                }
                            } else {
                                val dx = ev.x - lastX
                                val dy = ev.y - lastY
                                curOnOrbit(-dx * 0.0075f, dy * 0.0055f)
                            }
                            lastX = ev.x; lastY = ev.y
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            setDragging(false)
                            lastSpan = 0f
                        }
                    }
                    return true
                }
            }.also { viewRef[0] = it }
        },
        update = {
            renderer.scene = scene
        },
    )
}
