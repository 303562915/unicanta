package io.github.samolego.canta.ui.component

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Motion expressed in the tray's local coordinate frame: x right, y up. */
internal data class DockMotionFrame(
    /** Physical gravity projected into the screen plane, in units of g. */
    val gravityX: Float = 0f,
    val gravityY: Float = -1f,
    /** Linear acceleration of the phone/tray, in units of g. */
    val linearAccelerationX: Float = 0f,
    val linearAccelerationY: Float = 0f,
    /** Tray angular velocity and acceleration about the screen normal, in radians. */
    val angularVelocityZ: Float = 0f,
    val angularAccelerationZ: Float = 0f,
    /** Orientation delta from the pose in which this screen subscribed to sensors. */
    val relativeTiltX: Float = 0f,
    val relativeTiltY: Float = 0f,
    val linearShakeMagnitude: Float = 0f,
    val shakePulse: Float = 0f,
)

/** Deterministic initial condition, also useful for reproducible solver tests. */
internal data class DockBallSeed(
    val id: String,
    val x: Float,
    val y: Float,
    val velocityX: Float = 0f,
    val velocityY: Float = 0f,
)

internal data class DockBallPose(
    val id: String,
    val x: Float,
    val y: Float,
    val angle: Float,
    val velocityX: Float,
    val velocityY: Float,
)

internal data class DockPhysicsSnapshot(
    val balls: List<DockBallPose>,
    /** The configured/persisted target order; physics never changes slot ownership. */
    val slotOrder: List<String>,
    val magnetActive: Boolean,
    val settled: Boolean,
)

/**
 * Deterministic circle-body world for the settings Dock. Positions are dp, x is right and y is up.
 * Integration is fixed at 1/240 s; contacts use sequential impulses and static tray walls.
 * Bodies always retain their configured target IDs. When quiet, an elevated shuttle path swaps
 * adjacent out-of-order bodies through a real vacancy, then every body is attracted to its own slot.
 */
internal class DockPhysicsWorld(
    private val radius: Float = BALL_RADIUS_DP,
    initialSeeds: List<DockBallSeed> = emptyList(),
) {
    private class Body(
        val id: String,
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var targetX: Float,
        var targetY: Float,
    ) {
        var angle = 0f
        var spin = 0f
    }

    private enum class RestoreStage { LIFT, SLIDE, TRANSFER, LOWER }

    private data class RestoreSwap(
        val liftedId: String,
        val shiftedId: String,
        val leftX: Float,
        val rightX: Float,
        var stage: RestoreStage = RestoreStage.LIFT,
    )

    private val bodies = linkedMapOf<String, Body>()
    private val seeds = initialSeeds.associateBy { it.id }
    /** Immutable ownership order, replaced only if configure receives a different slot list. */
    private var order = emptyList<String>()
    private var widthDp = 1f
    /** The tray floor is y=0; valid circle centers are [radius, ceilingY-radius]. */
    private var ceilingY = DEFAULT_PLAY_HEIGHT_DP
    private var accumulator = 0.0
    private var quietSeconds = 0f
    private var magnetic = false
    private var settledSeconds = 0f
    private var restoreSwap: RestoreSwap? = null
    /** Temporary path layout only; this list never replaces configured slot ownership. */
    private var routeOrder = emptyList<String>()
    private var arranging = false

    /** The solver minimum width is exposed so rendering and hitboxes use identical coordinates. */
    fun requiredWidth(slotCount: Int): Float = if (slotCount <= 0) 0f else
        radius * 2f * slotCount + ROUTE_CLEARANCE * 2f * (slotCount - 1)

    /** Safe to call every frame: existing bodies are never reset or teleported. */
    fun configure(slotIds: List<String>, width: Float, playHeight: Float) {
        val ids = slotIds.distinct()
        if (ids.isEmpty()) return

        // Preserve enough height for a body to pass above a neighbor during the original-slot shuttle.
        val requiredHeight = MIN_PLAY_HEIGHT_DP
        val nextWidth = max(width, requiredWidth(ids.size))
        val nextCeiling = max(playHeight, requiredHeight)
        val dimensionsChanged = abs(nextWidth - widthDp) > CONFIG_EPSILON ||
            abs(nextCeiling - ceilingY) > CONFIG_EPSILON
        widthDp = nextWidth
        ceilingY = nextCeiling
        val previousOrder = order
        order = ids
        val spacing = widthDp / ids.size
        ids.forEachIndexed { index, id ->
            val anchorX = anchorX(index, ids.size, spacing)
            if (id !in bodies) {
                val seed = seeds[id]
                val subPixelRise = ((index * 7) % 4) * 0.12f
                val subPixelDrift = (((index * 11) % 5) - 2) * 0.55f
                bodies[id] = Body(
                    id = id,
                    x = seed?.x ?: anchorX,
                    y = seed?.y ?: radius + subPixelRise,
                    vx = seed?.velocityX ?: subPixelDrift,
                    vy = seed?.velocityY ?: (((index * 5) % 3) - 1) * 0.35f,
                    targetX = anchorX,
                    targetY = radius,
                )
            }
        }
        bodies.keys.retainAll(ids.toSet())
        if (previousOrder != ids || dimensionsChanged) {
            // Recompute route anchors from the new geometry without changing body positions.
            restoreSwap = null
            routeOrder = leftToRightOrder(ids)
            arranging = magnetic
            settledSeconds = 0f
        }
        updateAnchorTargets()
    }

    /** Advances by render time; elapsed time is consumed only in fixed-size physics steps. */
    fun advance(frameSeconds: Float, motion: DockMotionFrame): DockPhysicsSnapshot {
        if (bodies.isEmpty()) return snapshot()
        val dt = frameSeconds.coerceIn(0f, MAX_FRAME_SECONDS)
        // Gravity remains absolute for force integration; rest is defined relative to the pose
        // captured when sensors subscribed, so portrait-held and table-flat devices both settle.
        val quiet = abs(motion.relativeTiltX) < TILT_QUIET && abs(motion.relativeTiltY) < TILT_QUIET &&
            motion.linearShakeMagnitude < SHAKE_QUIET && motion.shakePulse < PULSE_QUIET &&
            abs(motion.angularVelocityZ) < GYRO_QUIET &&
            abs(motion.angularAccelerationZ) < ANGULAR_ACCEL_QUIET

        if (!quiet) {
            // Release magnetic forces immediately on any meaningful motion; ownership stays fixed.
            quietSeconds = 0f
            magnetic = false
            restoreSwap = null
            arranging = false
            settledSeconds = 0f
        }

        accumulator = (accumulator + dt.toDouble()).coerceAtMost(FIXED_STEP_SECONDS * MAX_SUB_STEPS)
        var steps = 0
        while (accumulator + TIME_EPSILON >= FIXED_STEP_SECONDS && steps < MAX_SUB_STEPS) {
            if (quiet) quietSeconds += FIXED_STEP
            if (!magnetic && quietSeconds >= MAGNET_SETTLE_DELAY) {
                magnetic = true
                routeOrder = leftToRightOrder(order)
                arranging = true
                settledSeconds = 0f
            }
            if (magnetic && !arranging && restoreSwap == null) startNextRestoreSwap()
            simulateStep(FIXED_STEP, motion)
            if (magnetic) {
                if (arranging && routeOrder.withIndex().all { (index, id) ->
                        val body = bodies[id] ?: return@all false
                        atTarget(body, anchorX(index, order.size, widthDp / order.size), radius)
                    }
                ) {
                    arranging = false
                }
                advanceRestoreStage()
            }
            if (magnetic && !arranging && restoreSwap == null && isSettled()) {
                settledSeconds += FIXED_STEP
            } else {
                settledSeconds = 0f
            }
            accumulator = max(0.0, accumulator - FIXED_STEP_SECONDS)
            steps++
        }
        return snapshot()
    }

    /** Poses follow the caller's configured slotIds order, not the transient physical x order. */
    fun poses(): List<DockBallPose> = order.mapNotNull { bodies[it]?.let(::pose) }

    /** Current physical x ordering. The configured slot order is used only to break exact ties. */
    fun leftToRightOrder(previousOrder: List<String> = order): List<String> {
        val rank = previousOrder.withIndex().associate { it.value to it.index }
        val byPosition = bodies.values.sortedWith(compareBy<Body> { it.x }.thenBy { rank[it.id] ?: Int.MAX_VALUE })
        // Apply hysteresis only within adjacent, epsilon-bounded clusters; the comparator itself stays transitive.
        val stable = mutableListOf<Body>()
        var start = 0
        while (start < byPosition.size) {
            var end = start + 1
            while (end < byPosition.size && byPosition[end].x - byPosition[start].x <= ORDER_HYSTERESIS_DP) end++
            stable += byPosition.subList(start, end).sortedBy { rank[it.id] ?: Int.MAX_VALUE }
            start = end
        }
        return stable.map { it.id }
    }

    fun isReadyToSleep(): Boolean = magnetic && settledSeconds >= SETTLED_DELAY

    fun currentSlotOrder(): List<String> = order.toList()

    private fun simulateStep(dt: Float, motion: DockMotionFrame) {
        val gravityX = motion.gravityX * GRAVITY_SCALE - motion.linearAccelerationX * LINEAR_SCALE
        val gravityY = motion.gravityY * GRAVITY_SCALE - motion.linearAccelerationY * LINEAR_SCALE
        val omega = motion.angularVelocityZ
        val alpha = motion.angularAccelerationZ
        val omegaSquared = omega * omega

        if (magnetic) prepareMagneticTargets()
        bodies.values.forEach { body ->
            // Rotating-tray acceleration: -alpha×r - omega×(omega×r) - 2omega×v.
            val rx = body.x
            val ry = body.y - ceilingY * 0.5f
            val rotationalX = alpha * ry + omegaSquared * rx + 2f * omega * body.vy
            val rotationalY = -alpha * rx + omegaSquared * ry - 2f * omega * body.vx
            val springX = if (magnetic) {
                (body.targetX - body.x) * MAGNET_STRENGTH - gravityX
            } else {
                0f
            }
            // Compensate projected gravity only while quiet magnetic guidance is active, so a
            // target above the floor is reachable and can be held without changing body position.
            val springY = if (magnetic) {
                (body.targetY - body.y) * MAGNET_STRENGTH - gravityY
            } else {
                0f
            }
            val ax = (gravityX + rotationalX + springX).coerceIn(-MAX_ACCELERATION, MAX_ACCELERATION)
            val ay = (gravityY + rotationalY + springY).coerceIn(-MAX_ACCELERATION, MAX_ACCELERATION)
            val damping = if (magnetic) MAGNET_DAMPING else AIR_DAMPING
            body.vx = (body.vx + ax * dt) * expDamping(damping, dt)
            body.vy = (body.vy + ay * dt) * expDamping(damping, dt)
            body.x += body.vx * dt
            body.y += body.vy * dt
            body.spin *= expDamping(if (magnetic) SPIN_DAMPING else AIR_DAMPING, dt)
            body.angle += body.spin * dt
        }

        repeat(SOLVER_ITERATIONS) {
            resolveCircleContacts()
            resolveWallContacts()
        }
    }

    /** Bodies not in the active swap are damped in place; route targets change only by force. */
    private fun prepareMagneticTargets() {
        bodies.values.forEach { body ->
            body.targetX = body.x
            body.targetY = body.y
        }
        if (arranging) {
            routeOrder.forEachIndexed { index, id ->
                val body = bodies[id] ?: return@forEachIndexed
                body.targetX = anchorX(index, order.size, widthDp / order.size)
                body.targetY = radius
            }
            return
        }
        val swap = restoreSwap
        if (swap == null) {
            updateAnchorTargets()
            return
        }
        val lifted = bodies[swap.liftedId] ?: return
        val shifted = bodies[swap.shiftedId] ?: return
        val upperY = ceilingY - radius
        when (swap.stage) {
            RestoreStage.LIFT -> {
                lifted.targetX = swap.leftX
                lifted.targetY = upperY
            }
            RestoreStage.SLIDE -> {
                lifted.targetX = swap.leftX
                lifted.targetY = upperY
                shifted.targetX = swap.leftX
                shifted.targetY = radius
            }
            RestoreStage.TRANSFER -> {
                lifted.targetX = swap.rightX
                lifted.targetY = upperY
                shifted.targetX = swap.leftX
                shifted.targetY = radius
            }
            RestoreStage.LOWER -> {
                lifted.targetX = swap.rightX
                lifted.targetY = radius
                shifted.targetX = swap.leftX
                shifted.targetY = radius
            }
        }
    }

    private fun startNextRestoreSwap() {
        if (!magnetic || restoreSwap != null || order.size < 2) return
        val targetRank = order.withIndex().associate { it.value to it.index }
        val physical = leftToRightOrder(order)
        val pair = physical.zipWithNext().firstOrNull { (left, right) ->
            (targetRank[left] ?: Int.MAX_VALUE) > (targetRank[right] ?: Int.MAX_VALUE)
        } ?: return
        val left = bodies[pair.first] ?: return
        val right = bodies[pair.second] ?: return
        // Leave a diameter-wide horizontal gap before raising either body. This prevents
        // a three-or-more-ball contact chain from pinning the shuttle's lift stage.
        val pairX = (left.x + right.x) * 0.5f
        val halfGap = min(radius + ROUTE_CLEARANCE, (right.x - left.x) * 0.5f)
        restoreSwap = RestoreSwap(
            liftedId = left.id,
            shiftedId = right.id,
            leftX = pairX - halfGap,
            rightX = pairX + halfGap,
        )
    }

    private fun advanceRestoreStage() {
        val swap = restoreSwap ?: return
        val lifted = bodies[swap.liftedId] ?: return
        val shifted = bodies[swap.shiftedId] ?: return
        val upperY = ceilingY - radius
        when (swap.stage) {
            RestoreStage.LIFT -> if (atTarget(lifted, swap.leftX, upperY)) {
                swap.stage = RestoreStage.SLIDE
            }
            RestoreStage.SLIDE -> if (atTarget(shifted, swap.leftX, radius)) {
                swap.stage = RestoreStage.TRANSFER
            }
            RestoreStage.TRANSFER -> if (atTarget(lifted, swap.rightX, upperY)) {
                swap.stage = RestoreStage.LOWER
            }
            RestoreStage.LOWER -> if (atTarget(lifted, swap.rightX, radius) &&
                atTarget(shifted, swap.leftX, radius)
            ) {
                restoreSwap = null
                updateAnchorTargets()
            }
        }
    }

    private fun atTarget(body: Body, x: Float, y: Float): Boolean {
        val dx = body.x - x
        val dy = body.y - y
        return dx * dx + dy * dy <= ROUTE_DISTANCE_SQUARED &&
            body.vx * body.vx + body.vy * body.vy <= ROUTE_SPEED_SQUARED &&
            abs(body.spin) <= ROUTE_SPIN
    }

    private fun resolveCircleContacts() {
        val items = bodies.values.toList()
        val diameter = radius * 2f
        for (i in 0 until items.lastIndex) {
            for (j in i + 1 until items.size) {
                val a = items[i]
                val b = items[j]
                val dx = b.x - a.x
                val dy = b.y - a.y
                val distanceSquared = dx * dx + dy * dy
                if (distanceSquared >= diameter * diameter) continue

                val distance = sqrt(distanceSquared)
                val (nx, ny) = if (distance > CONTACT_EPSILON) {
                    (dx / distance) to (dy / distance)
                } else {
                    stableNormal(a.id, b.id)
                }
                val penetration = diameter - distance
                val correction = min(MAX_POSITION_CORRECTION, max(0f, penetration - POSITION_SLOP) * POSITION_PERCENT)
                a.x -= nx * correction * 0.5f
                a.y -= ny * correction * 0.5f
                b.x += nx * correction * 0.5f
                b.y += ny * correction * 0.5f

                val relativeNormalVelocity = (b.vx - a.vx) * nx + (b.vy - a.vy) * ny
                if (relativeNormalVelocity >= 0f) continue
                val restitution = if (abs(relativeNormalVelocity) < RESTITUTION_THRESHOLD) 0f else RESTITUTION
                val normalImpulse = -(1f + restitution) * relativeNormalVelocity * 0.5f
                a.vx -= normalImpulse * nx
                a.vy -= normalImpulse * ny
                b.vx += normalImpulse * nx
                b.vy += normalImpulse * ny

                val tx = -ny
                val ty = nx
                val contactVelocityA = (a.vx - a.spin * radius * ny) * tx +
                    (a.vy + a.spin * radius * nx) * ty
                val contactVelocityB = (b.vx + b.spin * radius * ny) * tx +
                    (b.vy - b.spin * radius * nx) * ty
                val tangentSpeed = contactVelocityB - contactVelocityA
                // Two unit masses plus two disk inertias (I=mr²/2): 1+1+2+2 = 6.
                val inverseMassAndInertia = 6f
                val tangentImpulse = (-tangentSpeed / inverseMassAndInertia)
                    .coerceIn(-normalImpulse * FRICTION, normalImpulse * FRICTION)
                a.vx -= tangentImpulse * tx
                a.vy -= tangentImpulse * ty
                b.vx += tangentImpulse * tx
                b.vy += tangentImpulse * ty
                val spinDelta = 2f * tangentImpulse / radius
                a.spin -= spinDelta
                b.spin -= spinDelta
            }
        }
    }

    private fun resolveWallContacts() {
        val halfWidth = widthDp * 0.5f
        val minX = -halfWidth + radius
        val maxX = halfWidth - radius
        val maxY = ceilingY - radius
        bodies.values.forEach { body ->
            if (body.x < minX) {
                val ramp = body.y < radius + CORNER_RAMP_HEIGHT
                val nx = if (ramp) CORNER_NORMAL_X else 1f
                val ny = if (ramp) CORNER_NORMAL_Y else 0f
                resolveWall(body, nx, ny, minX - body.x)
                body.x = max(body.x, minX)
            }
            if (body.x > maxX) {
                val ramp = body.y < radius + CORNER_RAMP_HEIGHT
                val nx = if (ramp) -CORNER_NORMAL_X else -1f
                val ny = if (ramp) CORNER_NORMAL_Y else 0f
                resolveWall(body, nx, ny, body.x - maxX)
                body.x = min(body.x, maxX)
            }
            if (body.y < radius) {
                resolveWall(body, 0f, 1f, radius - body.y)
                body.y = max(body.y, radius)
            }
            if (body.y > maxY) {
                resolveWall(body, 0f, -1f, body.y - maxY)
                body.y = min(body.y, maxY)
            }
        }
    }

    private fun resolveWall(body: Body, nx: Float, ny: Float, penetration: Float) {
        val correction = min(MAX_POSITION_CORRECTION, max(0f, penetration - POSITION_SLOP) * POSITION_PERCENT)
        body.x += nx * correction
        body.y += ny * correction
        val normalSpeed = body.vx * nx + body.vy * ny
        if (normalSpeed < 0f) {
            val restitution = if (abs(normalSpeed) < RESTITUTION_THRESHOLD) 0f else RESTITUTION
            val normalImpulse = -(1f + restitution) * normalSpeed
            body.vx += normalImpulse * nx
            body.vy += normalImpulse * ny
            val tx = -ny
            val ty = nx
            val contactVx = body.vx + body.spin * radius * ny
            val contactVy = body.vy - body.spin * radius * nx
            val tangentSpeed = contactVx * tx + contactVy * ty
            // A unit mass and one disk inertia (I=mr²/2): 1+2 = 3.
            val tangentImpulse = (-tangentSpeed / 3f)
                .coerceIn(-normalImpulse * FRICTION, normalImpulse * FRICTION)
            body.vx += tangentImpulse * tx
            body.vy += tangentImpulse * ty
            body.spin -= 2f * tangentImpulse / radius
        }
    }

    private fun isSettled(): Boolean = bodies.values.all { body ->
        val anchor = anchorFor(body.id) ?: return@all false
        val dx = anchor.first - body.x
        val dy = radius - body.y
        body.vx * body.vx + body.vy * body.vy < SETTLED_SPEED_SQUARED &&
            dx * dx + dy * dy < SETTLED_DISTANCE_SQUARED && abs(body.spin) < SETTLED_SPIN
    }

    private fun updateAnchorTargets() {
        bodies.values.forEach { body ->
            val anchor = anchorFor(body.id) ?: return@forEach
            body.targetX = anchor.first
            body.targetY = radius
        }
    }

    private fun anchorFor(id: String): Pair<Float, Float>? {
        val index = order.indexOf(id)
        if (index < 0) return null
        return anchorX(index, order.size, widthDp / order.size) to radius
    }

    private fun anchorX(index: Int, count: Int, spacing: Float): Float =
        (index - ((count - 1) / 2f)) * spacing

    private fun clampAll() = resolveWallContacts()

    private fun snapshot() = DockPhysicsSnapshot(
        balls = poses(),
        slotOrder = order.toList(),
        magnetActive = magnetic,
        settled = isReadyToSleep(),
    )

    private fun pose(body: Body) = DockBallPose(body.id, body.x, body.y, body.angle, body.vx, body.vy)

    private fun stableNormal(idA: String, idB: String): Pair<Float, Float> {
        val angle = ((idA.hashCode().toLong() * 31L + idB.hashCode().toLong()).and(0xffffL) / 65535f) * PI2
        return cos(angle) to sin(angle)
    }

    private fun expDamping(rate: Float, seconds: Float): Float =
        kotlin.math.exp((-rate * seconds).toDouble()).toFloat()

    companion object {
        const val BALL_RADIUS_DP = 18f
        const val DEFAULT_PLAY_HEIGHT_DP = 76f
        const val MIN_PLAY_HEIGHT_DP = BALL_RADIUS_DP * 2f + ROUTE_CLEARANCE + BALL_RADIUS_DP * 2f
        private const val FIXED_STEP = 1f / 240f
        private const val FIXED_STEP_SECONDS = 1.0 / 240.0
        private const val TIME_EPSILON = 1e-9
        private const val MAX_SUB_STEPS = 12
        private const val MAX_FRAME_SECONDS = 0.05f
        private const val CONFIG_EPSILON = 0.001f
        private const val MAGNET_SETTLE_DELAY = 0.4f
        private const val SETTLED_DELAY = 0.18f
        private const val TILT_QUIET = 0.07f
        private const val SHAKE_QUIET = 0.08f
        private const val PULSE_QUIET = 0.01f
        private const val GYRO_QUIET = 0.18f
        private const val ANGULAR_ACCEL_QUIET = 2f
        private const val GRAVITY_SCALE = 1450f
        private const val LINEAR_SCALE = 1100f
        private const val MAGNET_STRENGTH = 400f
        private const val MAGNET_DAMPING = 32f
        private const val AIR_DAMPING = 0.34f
        private const val SPIN_DAMPING = 1.4f
        private const val RESTITUTION = 0.42f
        private const val RESTITUTION_THRESHOLD = 12f
        private const val FRICTION = 0.18f
        private const val POSITION_SLOP = 0.05f
        private const val POSITION_PERCENT = 0.72f
        private const val MAX_POSITION_CORRECTION = BALL_RADIUS_DP * 0.24f
        private const val MAX_ACCELERATION = 6000f
        // Lower side corners are beveled: horizontal impacts there carry an upward component.
        private const val CORNER_RAMP_HEIGHT = 13f
        private const val CORNER_NORMAL_X = 0.8f
        private const val CORNER_NORMAL_Y = 0.6f
        private const val SOLVER_ITERATIONS = 10
        private const val CONTACT_EPSILON = 0.001f
        private const val ORDER_HYSTERESIS_DP = 2f
        private const val SETTLED_SPEED_SQUARED = 6f
        private const val SETTLED_DISTANCE_SQUARED = 2.25f
        private const val SETTLED_SPIN = 0.08f
        private const val ROUTE_DISTANCE_SQUARED = 4f
        private const val ROUTE_CLEARANCE = 4f
        private const val ROUTE_SPEED_SQUARED = 9f
        private const val ROUTE_SPIN = 0.12f
        private const val PI2 = 6.2831855f
    }
}
