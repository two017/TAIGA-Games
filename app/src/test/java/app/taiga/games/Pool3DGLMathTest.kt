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

    @Test
    fun cueStickPositiveRotateYRaisesButtUpwardAndRightEnglishHitsRightSide() {
        val rot = Mat4.rotateY(Math.toRadians(44.0).toFloat())
        val butt = Mat4.transformPoint(rot, -1.0f, 0f, 0f)
        assertTrue("Expected butt to lift above slate (+Z), got z=${butt.z}", butt.z > 0.6f)
        assertTrue("Expected butt behind cue ball (-X), got x=${butt.x}", butt.x < -0.6f)

        // With cue facing +X (yaw = 0), right side of ball is -Y
        val cueRight = Mat4.transformPoint(Mat4.rotateZ(0f), 0f, -1f, 0f)
        assertEquals(0f, cueRight.x, 1e-4f)
        assertEquals(-1f, cueRight.y, 1e-4f)
    }

    @Test
    fun physicsRightEnglishProducesRunningRightReboundOffFarRail() {
        val balls = listOf(Pool3D.Ball(0, 0.40, 0.0))
        // Right English (+tipX) aimed straight at the far +X rail produces CCW (wz > 0) spin and rebounds toward -Y (right)
        val res = Pool3D.simulate(balls, Pool3D.ShotInput(aimYaw = 0.0, elevationDeg = 4.0, tipX = 0.55, tipY = 0.0, power = 0.6))
        val endCue = res.finalBalls.first { it.id == 0 }
        assertTrue("Expected right english to deflect cue toward -Y (right) after +X rail hit, got y=${endCue.y}", endCue.y < -0.02)
    }

    @Test
    fun cueConstraintRestrictsTipNearRailAndElevatesForObstacleBall() {
        val nearRail = listOf(Pool3D.Ball(0, -Pool3D.HALF_W + Pool3D.BALL_R + 0.01, 0.0))
        val cRail = Pool3D.cueConstraint(nearRail, aimYaw = 0.0)
        assertEquals("RAIL", cRail.reason)
        assertTrue("Frozen to rail must elevate cue stick above wood rail lip, got ${cRail.minElevationDeg}", cRail.minElevationDeg > 15.0)
        assertTrue("Frozen to rail must restrict low tip strikes, got minTipY=${cRail.minTipY}", cRail.minTipY > 0.15)

        val blockedBehind = listOf(Pool3D.Ball(0, 0.0, 0.0), Pool3D.Ball(6, -0.11, 0.0))
        val cBall = Pool3D.cueConstraint(blockedBehind, aimYaw = 0.0)
        assertEquals("BALL", cBall.reason)
        assertTrue("Expected elevation to clear obstacle ball, got ${cBall.minElevationDeg}", cBall.minElevationDeg > 25.0)
    }

    @Test
    fun cornerCastingAndConicalLegMeshesHaveValidIndices() {
        val cast = Mesh3D.pocketCasting(0.05f, 0.09f, 0.08f, 0f, Math.PI.toFloat(), 16)
        val vc = cast.vertices.size / Mesh3D.FLOATS_PER_VERTEX
        assertTrue(cast.indices.isNotEmpty())
        assertTrue(cast.indices.all { it in 0 until vc })

        val leg = Mesh3D.taperedVerticalZ(0.07f, 0.045f, 0.62f, 18)
        val vl = leg.vertices.size / Mesh3D.FLOATS_PER_VERTEX
        assertTrue(leg.indices.isNotEmpty())
        assertTrue(leg.indices.all { it in 0 until vl })
    }

    @Test
    fun orbitCameraProjectToScreenMatchesRaycast() {
        val cam = OrbitCamera(
            yawRad = (-Math.PI / 2.0).toFloat(),
            pitchRad = 0.85f,
            distance = 1.9f,
            target = Vec3(0f, 0f, 0.032f),
        )
        val center = cam.projectToScreen(Vec3(0f, 0f, 0.032f), 1080f, 2400f)
        assertNotNull(center)
        assertEquals(540f, center!!.first, 1.5f)
        assertEquals(1200f, center.second, 1.5f)

        val offPt = Vec3(0.32f, -0.14f, 0.032f)
        val screenPt = cam.projectToScreen(offPt, 1080f, 2400f)
        assertNotNull(screenPt)
        val roundTrip = cam.intersectPlaneZ(screenPt!!.first, screenPt.second, 1080f, 2400f, 0.032f)
        assertNotNull(roundTrip)
        assertEquals(offPt.x, roundTrip!!.x, 2e-3f)
        assertEquals(offPt.y, roundTrip.y, 2e-3f)
    }

    @Test
    fun computeAimShotFramesCueTargetAndPocket() {
        val cue = Vec3(0.42f, -0.18f, 0.032f)
        val target = Vec3(0.66f, 0.14f, 0.032f)
        val pocket = Vec3(0.88f, 0.44f, 0.02f)
        val cam = CameraRig.computeAimShot(
            cuePos = cue,
            aimYawRad = 0.92f,
            targetPos = target,
            pocketPos = pocket,
            yawOffsetRad = 0f,
            pitchRad = 0.56f,
            userDistScale = 1f,
            tableHalfW = 0.88f,
            tableHalfH = 0.44f,
        )
        assertTrue("Expected camera target X to travel toward shot line (> 0.5), got ${cam.target.x}", cam.target.x > 0.5f)
        assertTrue("Expected camera target Y to shift upward toward target/pocket (> 0.05), got ${cam.target.y}", cam.target.y > 0.05f)
        assertTrue("Expected reasonable framing distance", cam.distance in 1.1f..2.6f)
    }
}
