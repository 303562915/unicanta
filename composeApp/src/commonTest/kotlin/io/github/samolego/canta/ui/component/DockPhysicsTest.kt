package io.github.samolego.canta.ui.component

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DockPhysicsTest {
    @Test
    fun opposingCirclesExchangeVelocityWithoutLosingMomentumOrOverlapping() {
        val world = DockPhysicsWorld(
            initialSeeds = listOf(
                DockBallSeed("left", x = -20f, y = 44f, velocityX = 40f),
                DockBallSeed("right", x = 20f, y = 44f, velocityX = -40f),
            ),
        )
        world.configure(listOf("left", "right"), width = 300f, playHeight = 76f)

        repeat(4) { world.advance(0.05f, stillMotion()) }

        val (left, right) = world.poses()
        assertTrue(left.velocityX < 0f, "left ball should rebound left")
        assertTrue(right.velocityX > 0f, "right ball should rebound right")
        assertTrue(abs(left.velocityX + right.velocityX) < 0.5f, "equal masses conserve horizontal momentum")
        assertTrue(distance(left, right) >= 2f * DockPhysicsWorld.BALL_RADIUS_DP - 0.1f)
    }

    @Test
    fun hysteresisOrderingRemainsTransitiveAcrossNearAndFarPositions() {
        val world = DockPhysicsWorld(
            initialSeeds = listOf(
                DockBallSeed("a", x = 0f, y = 42f),
                DockBallSeed("b", x = 1f, y = 42f),
                DockBallSeed("c", x = 2.9f, y = 42f),
            ),
        )
        world.configure(listOf("c", "b", "a"), width = 300f, playHeight = 76f)
        val seedPositions = world.poses().associate { it.id to it.x }
        assertTrue(abs(seedPositions.getValue("a") - 0f) < 0.001f)
        assertTrue(abs(seedPositions.getValue("b") - 1f) < 0.001f)
        assertTrue(abs(seedPositions.getValue("c") - 2.9f) < 0.001f)

        val order = world.leftToRightOrder(listOf("c", "b", "a"))

        assertEquals(listOf("b", "a", "c"), order)
    }

    @Test
    fun coincidentCentersSeparateWithFiniteState() {
        val world = DockPhysicsWorld(
            initialSeeds = listOf(
                DockBallSeed("a", x = 0f, y = 44f),
                DockBallSeed("b", x = 0f, y = 44f),
            ),
        )
        world.configure(listOf("a", "b"), width = 300f, playHeight = 76f)

        repeat(3) { world.advance(1f / 60f, stillMotion()) }

        val poses = world.poses()
        assertTrue(poses.all { it.x.isFinite() && it.y.isFinite() && it.velocityX.isFinite() && it.velocityY.isFinite() })
        assertTrue(distance(poses[0], poses[1]) >= 2f * DockPhysicsWorld.BALL_RADIUS_DP - 0.1f)
    }

    @Test
    fun angularAccelerationProducesOppositeVerticalAccelerationOnOppositeSides() {
        val positive = angularWorld()
        val negative = angularWorld()
        repeat(6) {
            positive.advance(0.05f, stillMotion().copy(angularAccelerationZ = 6f))
            negative.advance(0.05f, stillMotion().copy(angularAccelerationZ = -6f))
        }

        val positiveLeft = positive.poses().first { it.id == "left" }
        val positiveRight = positive.poses().first { it.id == "right" }
        val negativeLeft = negative.poses().first { it.id == "left" }
        val negativeRight = negative.poses().first { it.id == "right" }
        assertTrue(positiveRight.y < positiveLeft.y - 1f)
        assertTrue(negativeRight.y > negativeLeft.y + 1f)
    }

    @Test
    fun leftAndRightTiltGatherBallsAtTheirRespectiveWalls() {
        val rightWorld = edgeWorld()
        val leftWorld = edgeWorld()
        repeat(30) {
            rightWorld.advance(0.05f, stillMotion().copy(gravityX = 1f, relativeTiltX = 1f))
            leftWorld.advance(0.05f, stillMotion().copy(gravityX = -1f, relativeTiltX = -1f))
        }

        val maxX = 300f / 2f - DockPhysicsWorld.BALL_RADIUS_DP
        val rightXs = rightWorld.poses().map { it.x }
        val leftXs = leftWorld.poses().map { it.x }
        assertTrue(rightXs.average() > 80.0)
        assertTrue(leftXs.average() < -80.0)
        assertTrue(rightXs.all { it in -maxX..maxX })
        assertTrue(leftXs.all { it in -maxX..maxX })
    }

    @Test
    fun disabledMotionKeepsBallsStillDespitePhoneMovement() {
        val ids = listOf("a", "b")
        val world = DockPhysicsWorld(
            initialSeeds = listOf(
                DockBallSeed("a", x = -80f, y = 48f, velocityX = 25f, velocityY = -10f),
                DockBallSeed("b", x = 75f, y = 42f, velocityX = -12f, velocityY = 8f),
            ),
        )
        world.configure(ids, width = 200f, playHeight = 76f)
        val vigorousShake = DockMotionFrame(
            gravityX = 1f,
            gravityY = -1f,
            linearAccelerationX = 2f,
            linearAccelerationY = -2f,
            angularVelocityZ = 4f,
            angularAccelerationZ = 30f,
            relativeTiltX = 1f,
            relativeTiltY = 1f,
            linearShakeMagnitude = 2f,
            shakePulse = 1f,
        )

        repeat(20) {
            val snapshot = world.advance(1f / 60f, vigorousShake, motionEnabled = false)
            assertEquals(ids, snapshot.slotOrder)
        }

        val byId = world.poses().associateBy { it.id }
        assertEquals(ids, world.currentSlotOrder())
        ids.forEachIndexed { index, id ->
            val ball = byId.getValue(id)
            assertTrue(ball.velocityX == 0f && ball.velocityY == 0f && ball.angle == 0f)
            assertTrue(abs(ball.x - ((index - 0.5f) * 100f)) < 0.01f)
            assertTrue(abs(ball.y - DockPhysicsWorld.BALL_RADIUS_DP) < 0.01f)
        }
    }

    @Test
    fun fixedShakeProducesVerticalSpreadAndPhysicalReorderingWithoutChangingSlotOwnership() {
        val ids = (0 until 6).map { "app$it" }
        val initial = ids.mapIndexed { index, id ->
            DockBallSeed(id, x = (index - (ids.lastIndex / 2f)) * 50f, y = 18f)
        }
        val world = DockPhysicsWorld(initialSeeds = initial)
        world.configure(ids, width = 300f, playHeight = 76f)
        assertEquals(ids, world.leftToRightOrder(), "seed begins in configured physical order")

        repeat(240) { frameIndex ->
            val horizontal = if ((frameIndex / 8) % 2 == 0) 1f else -1f
            val shaking = DockMotionFrame(
                gravityX = horizontal,
                gravityY = 0f,
                linearShakeMagnitude = 0.9f,
                shakePulse = 1f,
            )
            world.advance(1f / 60f, shaking)
        }

        val poses = world.poses()
        assertTrue(poses.maxOf { it.y } - poses.minOf { it.y } > 30f)
        assertTrue(world.leftToRightOrder() != ids, "active physical order can differ from target slot ownership")
        assertEquals(ids, world.currentSlotOrder())
        assertEquals(ids, world.advance(0f, stillMotion()).slotOrder)
    }

    @Test
    fun equalHeightBallsBreakSymmetryDuringHorizontalShakeAtBeveledCorners() {
        val ids = (0 until 6).map { "app$it" }
        val seeds = ids.mapIndexed { index, id ->
            DockBallSeed(id, x = (index - (ids.lastIndex / 2f)) * 50f, y = 18f)
        }
        val world = DockPhysicsWorld(initialSeeds = seeds)
        world.configure(ids, width = 300f, playHeight = 76f)

        repeat(240) { frameIndex ->
            val direction = if ((frameIndex / 8) % 2 == 0) 1f else -1f
            world.advance(
                1f / 60f,
                DockMotionFrame(
                    gravityX = direction,
                    gravityY = 0f,
                    linearShakeMagnitude = 0.9f,
                    shakePulse = 1f,
                ),
            )
        }

        val poses = world.poses()
        assertTrue(poses.maxOf { it.y } - poses.minOf { it.y } > 8f)
        assertEquals(ids, world.currentSlotOrder())
    }

    @Test
    fun shuffledAndReverseSeedsSettleInDistinctMagneticSlots() {
        val ids = (0 until 6).map { "app$it" }
        val seeds = listOf(
            reversedSeed(ids),
            shuffledSeed(ids),
        )
        seeds.forEach { initial ->
            val world = DockPhysicsWorld(initialSeeds = initial)
            // The solver clamps a too-small height to its two-diameter floor.
            world.configure(ids, width = 300f, playHeight = 40f)
            val resting = magneticRestMotion()
            var snapshot = world.advance(0f, resting)
            repeat(2_700) {
                if (!snapshot.settled) snapshot = world.advance(1f / 60f, resting)
            }

            assertTrue(snapshot.settled, "balls did not settle back to their configured anchors")
            assertTrue(snapshot.magnetActive)
            val settledOrder = world.currentSlotOrder()
            assertTrue(settledOrder != ids, "a completed shake captures the new settled order")
            assertEquals(world.leftToRightOrder(ids), settledOrder)
            val byId = snapshot.balls.associateBy { it.id }
            ids.forEach { id ->
                val index = settledOrder.indexOf(id)
                val expectedX = (index - ((ids.size - 1) / 2f)) * (300f / ids.size)
                val ball = byId.getValue(id)
                assertTrue(abs(ball.x - expectedX) < 1.6f, "$id should return to its magnetic slot x")
                assertTrue(abs(ball.y - DockPhysicsWorld.BALL_RADIUS_DP) < 1.6f, "$id should return to the slot floor")
            }
            for (i in snapshot.balls.indices) {
                for (j in i + 1 until snapshot.balls.size) {
                    assertTrue(distance(snapshot.balls[i], snapshot.balls[j]) >= 36f - 0.1f)
                }
            }
        }
    }

    @Test
    fun fixedStepSimulationIsConsistentAcrossRenderRates() {
        val results = listOf(30, 60, 120).map { renderHz ->
            val world = DockPhysicsWorld(
                initialSeeds = listOf(DockBallSeed("ball", x = -70f, y = 44f, velocityX = 4f)),
            )
            world.configure(listOf("ball"), width = 300f, playHeight = 76f)
            val frame = stillMotion().copy(
                gravityX = 0.35f,
                gravityY = -0.2f,
                relativeTiltX = 0.35f,
                relativeTiltY = -0.2f,
            )
            repeat(renderHz * 2) { world.advance(1f / renderHz, frame) }
            world.poses().single()
        }

        val reference = results[1]
        results.forEach { pose ->
            assertTrue(abs(pose.x - reference.x) < 0.75f, "x should be independent of render refresh rate")
            assertTrue(abs(pose.y - reference.y) < 0.75f, "y should be independent of render refresh rate")
            assertTrue(abs(pose.velocityX - reference.velocityX) < 3f)
            assertTrue(abs(pose.velocityY - reference.velocityY) < 3f)
        }
    }

    @Test
    fun narrowAndDeepSeedsRemainInsideConfiguredVisibleWalls() {
        val seeds = listOf(
            DockBallSeed("top", x = 0f, y = 220f),
            DockBallSeed("bottom", x = 0f, y = -140f),
            DockBallSeed("left", x = -180f, y = 50f),
            DockBallSeed("right", x = 180f, y = 50f),
        )
        val world = DockPhysicsWorld(initialSeeds = seeds)
        world.configure(seeds.map { it.id }, width = 180f, playHeight = 40f)

        repeat(240) { world.advance(1f / 60f, stillMotion()) }

        val minX = -180f / 2f + DockPhysicsWorld.BALL_RADIUS_DP
        val maxX = 180f / 2f - DockPhysicsWorld.BALL_RADIUS_DP
        val minY = DockPhysicsWorld.BALL_RADIUS_DP
        val maxY = DockPhysicsWorld.MIN_PLAY_HEIGHT_DP - DockPhysicsWorld.BALL_RADIUS_DP
        assertTrue(world.poses().all { pose ->
            pose.x in minX..maxX && pose.y in minY..maxY
        })
    }

    @Test
    fun configureResizeUpdatesAnchorsWithoutTeleportingBodies() {
        val world = DockPhysicsWorld(
            initialSeeds = listOf(DockBallSeed("a", x = -20f, y = 42f), DockBallSeed("b", x = 20f, y = 42f)),
        )
        world.configure(listOf("a", "b"), width = 300f, playHeight = 76f)
        val before = world.poses().associateBy { it.id }

        world.configure(listOf("a", "b"), width = 360f, playHeight = 96f)

        world.poses().forEach { after ->
            val original = before.getValue(after.id)
            assertEquals(original.x, after.x)
            assertEquals(original.y, after.y)
        }
        assertFalse(world.advance(0f, stillMotion()).settled)
    }

    private fun angularWorld() = DockPhysicsWorld(
        initialSeeds = listOf(
            DockBallSeed("left", x = -28f, y = 50f),
            DockBallSeed("right", x = 28f, y = 50f),
        ),
    ).apply { configure(listOf("left", "right"), width = 300f, playHeight = 100f) }

    private fun edgeWorld() = DockPhysicsWorld(
        initialSeeds = listOf(
            DockBallSeed("left", x = -20f, y = 18f),
            DockBallSeed("right", x = 20f, y = 18f),
        ),
    ).apply { configure(listOf("left", "right"), width = 300f, playHeight = 76f) }

    private fun reversedSeed(ids: List<String>): List<DockBallSeed> = ids.mapIndexed { index, id ->
        val reverseIndex = ids.lastIndex - index
        DockBallSeed(id, x = (reverseIndex - (ids.lastIndex / 2f)) * 50f, y = 18f)
    }

    private fun shuffledSeed(ids: List<String>): List<DockBallSeed> {
        val permutation = listOf(2, 5, 1, 4, 0, 3)
        return ids.mapIndexed { index, id ->
            DockBallSeed(id, x = (permutation[index] - (ids.lastIndex / 2f)) * 50f, y = 18f)
        }
    }

    private fun stillMotion() = DockMotionFrame(gravityX = 0f, gravityY = 0f)

    private fun magneticRestMotion() = DockMotionFrame(
        gravityX = 0f,
        gravityY = -0.6f,
        relativeTiltX = 0f,
        relativeTiltY = 0f,
    )

    private fun distance(a: DockBallPose, b: DockBallPose): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }
}
