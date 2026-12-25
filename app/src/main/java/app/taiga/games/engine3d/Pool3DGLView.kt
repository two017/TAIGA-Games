package app.taiga.games.engine3d

import android.opengl.GLSurfaceView
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.hypot

/**
 * Interactive OpenGL ES 3.0 viewport for Pool 3D.
 * Supports:
 * - Single-finger drag to orbit the 3D camera (or drag the cue ball directly when ball-in-hand is active)
 * - Two-finger pinch to zoom camera distance
 * - Exact 3D raycast intersection with the slate plane for effortless ball-in-hand placement
 */
@Composable
fun Pool3DGLView(
    scene: Pool3DSceneState,
    modifier: Modifier = Modifier,
    onOrbit: (dYaw: Float, dPitch: Float) -> Unit,
    onZoom: (scale: Float) -> Unit,
    onDragCueBall: (x: Double, y: Double) -> Unit,
) {
    val renderer = remember { Pool3DGLRenderer() }
    renderer.scene = scene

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
                            draggingCue = false
                            if (s.ballInHand) {
                                val hit = s.camera.intersectPlaneZ(ev.x, ev.y, width.toFloat(), height.toFloat(), s.ballR)
                                val cue = s.balls.firstOrNull { it.id == 0 }
                                if (hit != null && cue != null) {
                                    val dist = hypot(hit.x - cue.x, hit.y - cue.y)
                                    if (dist < s.ballR * 4.5f) {
                                        draggingCue = true
                                    }
                                }
                            }
                            parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        MotionEvent.ACTION_POINTER_DOWN -> {
                            if (ev.pointerCount >= 2) {
                                draggingCue = false
                                lastSpan = hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1))
                            }
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (ev.pointerCount >= 2) {
                                val span = hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1))
                                if (lastSpan > 1f && span > 1f) {
                                    onZoom(lastSpan / span)
                                }
                                lastSpan = span
                            } else if (draggingCue && s.ballInHand) {
                                val hit = s.camera.intersectPlaneZ(ev.x, ev.y, width.toFloat(), height.toFloat(), s.ballR)
                                if (hit != null) {
                                    onDragCueBall(hit.x.toDouble(), hit.y.toDouble())
                                }
                            } else {
                                val dx = ev.x - lastX
                                val dy = ev.y - lastY
                                onOrbit(-dx * 0.0075f, dy * 0.0055f)
                            }
                            lastX = ev.x; lastY = ev.y
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            draggingCue = false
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
