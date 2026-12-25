package app.taiga.games

import app.taiga.games.engine3d.CameraRig
import app.taiga.games.engine3d.Mat4
import app.taiga.games.engine3d.Mesh3D
import app.taiga.games.engine3d.OrbitCamera
import app.taiga.games.engine3d.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Pool3DGLMathTest {

    @Test
    fun matrixMultiplyInvertRoundTripsToIdentity() {
        val t = Mat4.translate(0.5f, -0.3f, 0.12f)
        val r = Mat4.rotateZ(0.75f)
        val m = Mat4.multiply(t, r)
        val inv = Mat4.invert(m)
        val prod = Mat4.multiply(m, inv)
        val id = Mat4.identity()
        for (i in 0..15) {
            assertEquals("index $i", id[i], prod[i], 1e-4f)
        }
    }

    @Test
    fun orbitCameraRaycastHitsCenterOfSlatePlane() {
        val cam = OrbitCamera(
            yawRad = (-Math.PI / 2.0).toFloat(),
            pitchRad = 1.0f,
            distance = 2.0f,
            target = Vec3(0f, 0f, 0.032f),
        )
        val hit = cam.intersectPlaneZ(500f, 500f, 1000f, 1000f, 0.032f)
        assertNotNull(hit)
        assertEquals(0f, hit!!.x, 1e-3f)
        assertEquals(0f, hit.y, 1e-3f)
        assertEquals(0.032f, hit.z, 1e-3f)
    }

    @Test
    fun sphereAndCueMeshesHaveValidIndexBounds() {
        val sphere = Mesh3D.sphere(stacks = 12, slices = 16)
        val vCount = sphere.vertices.size / Mesh3D.FLOATS_PER_VERTEX
        assertTrue(sphere.indices.isNotEmpty())
        assertTrue(sphere.indices.all { it in 0 until vCount })

        val cue = Mesh3D.taperedStick(0.006f, 0.015f, 1.2f, 12)
        val cvCount = cue.vertices.size / Mesh3D.FLOATS_PER_VERTEX
        assertTrue(cue.indices.all { it in 0 until cvCount })
    }

    @Test
    fun cameraRigFollowsMovingActionAndDampsSmoothly() {
        val rig = CameraRig(OrbitCamera(yawRad = 0f, pitchRad = 0.5f, distance = 1.8f, target = Vec3(0f, 0f, 0.03f)))
        val desired = CameraRig.computeActionShot(
            positions = listOf(Vec3(-0.3f, 0.0f, 0.032f), Vec3(0.45f, 0.12f, 0.032f)),
            speeds = listOf(0.2f, 2.4f),
            baseYawRad = 0.2f,
            isReplay = true,
            replayProgress = 0.5f,
            tableHalfW = 0.88f,
            tableHalfH = 0.44f,
        )
        assertTrue("Expected target X biased toward fast ball, got ${desired.target.x}", desired.target.x > 0.35f)
        val stepped = rig.update(desired, dtSec = 0.05f, responsiveness = 6.0f)
        assertTrue("Expected damped move between start and desired", stepped.target.x > 0f && stepped.target.x < desired.target.x)
        assertTrue("Expected replay sweep angle to differ from base yaw", abs(desired.yawRad - 0.2f) > 0.3f)
    }
}
