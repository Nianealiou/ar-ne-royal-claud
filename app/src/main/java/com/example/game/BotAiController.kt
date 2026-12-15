package com.example.game

import com.example.data.GameCatalog
import com.example.math.*
import kotlin.math.*

object BotAiController {

    fun createBotState(botDiff: Int): BotAiState {
        val d = botDiff.coerceIn(0, 3)
        val skill = when (d) {
            0 -> randRange(0.28f, 0.45f)
            1 -> randRange(0.50f, 0.85f)
            2 -> randRange(0.85f, 1.10f)
            else -> randRange(1.10f, 1.35f)
        }
        val dmgK = when (d) {
            0 -> randRange(0.30f, 0.48f)
            1 -> randRange(0.55f, 0.80f)
            2 -> randRange(0.80f, 1.00f)
            else -> randRange(0.95f, 1.15f)
        }
        val aimErr = floatArrayOf(0.14f, 0.07f, 0.03f, 0.01f)[d]
        return BotAiState(skill = skill, dmgK = dmgK, aimErr = aimErr, think = (Math.random() * 0.3).toFloat())
    }

    fun updateBot(bot: Fighter, dt: Float, sim: GameSimulation) {
        val ai = bot.ai ?: return
        val world = sim.world ?: return

        if (bot.mode == "plane") {
            if (sim.plane.t >= bot.planeJumpDelay) {
                val dxL = -bot.planeLocalX
                val dzL = -8.6f - bot.planeLocalZ
                val distL = hypot(dxL, dzL).coerceAtLeast(0.01f)
                val speed = 3.6f
                val vxL = (dxL / distL) * speed
                val vzL = (dzL / distL) * speed
                bot.planeLocalX += vxL * dt
                bot.planeLocalZ += vzL * dt
                val cP = cos(sim.plane.yaw); val sP = sin(sim.plane.yaw)
                val wx = vxL * cP + vzL * sP
                val wz = -vxL * sP + vzL * cP
                bot.vel.set(wx, 0f, wz)
                bot.yaw = atan2(-wx, -wz)
                sim.planeLocalToWorld(bot.planeLocalX, 3.03f, bot.planeLocalZ, bot.pos)
                if (bot.planeLocalZ <= -8.15f) {
                    sim.jumpFromPlane(bot)
                }
            } else {
                bot.vel.set(0f, 0f, 0f)
                bot.yaw = sim.plane.yaw
                sim.planeLocalToWorld(bot.planeLocalX, 3.03f, bot.planeLocalZ, bot.pos)
            }
            return
        }
        if (bot.mode == "drop" || bot.mode == "chute") {
            val tgt = sim.zone.center
            val dx = tgt.x - bot.pos.x
            val dz = tgt.z - bot.pos.z
            val d = hypot(dx, dz).coerceAtLeast(1f)
            bot.yaw = atan2(-dx, -dz)
            val spd = if (bot.mode == "drop") 11f else 7.5f
            bot.vel.x = lerpF(bot.vel.x, (dx / d) * spd, dt * 3f)
            bot.vel.z = lerpF(bot.vel.z, (dz / d) * spd, dt * 3f)
            if (bot.mode == "drop" && bot.pos.y < 36f) {
                sim.openChute(bot)
            }
            sim.stepAirborneFighter(bot, dt)
            return
        }

        // Reload if mag empty
        val slot = bot.activeWeaponSlot()
        val wStat = bot.activeWeaponStat()
        if (slot != null && wStat != null && !wStat.isMelee && slot.mag <= 0 && bot.reloadT < 0f && slot.res > 0) {
            sim.startReload(bot)
        }

        ai.think -= dt
        ai.repath -= dt
        ai.goalT -= dt
        ai.avoidT = max(0f, ai.avoidT - dt)
        ai.jetBoostT = max(0f, ai.jetBoostT - dt)
        ai.jumpReq = false

        // Always keep flag-carrier heading cleanly to own team base
        if (bot.carryingFlagId >= 0) {
            sim.bases.firstOrNull { it.team == bot.team }?.let { myBase ->
                if (ai.state != "flag" || ai.goal == null || ai.goal!!.distXZ(myBase.pos) > 2f) {
                    ai.goal = myBase.pos.clone()
                    ai.state = "flag"
                    ai.path = null
                    ai.pi = 0
                    ai.goalT = 6f
                }
            }
        }

        if (ai.think <= 0f) {
            ai.think = randRange(0.18f, 0.34f)
            scanEnemies(bot, sim, world)
            if (ai.tgtId < 0 || bot.carryingFlagId >= 0) {
                chooseRoamOrObjectiveGoal(bot, sim, world)
            }
            // Pick up nearby loot or open chests
            checkNearbyInteractions(bot, sim)
        }

        val target = sim.fighters.firstOrNull { it.id == ai.tgtId && it.alive && it.mode != "plane" }
        var moveX = 0f
        var moveZ = 0f
        var wantSprint = false
        val carryingFlag = bot.carryingFlagId >= 0

        if (target != null && !carryingFlag && sim.timeSec - ai.seenT < 2.4f) {
            // Engage target
            val tx = target.pos.x - bot.pos.x
            val tz = target.pos.z - bot.pos.z
            val dist = hypot(tx, tz).coerceAtLeast(0.01f)
            val enemyChest = target.chestPos()
            val myEye = bot.eyePos()
            if (target.stance == 0 && dist > 25f && Math.random() < 0.15) enemyChest.y += 0.3f

            val desiredYaw = atan2(-(enemyChest.x - myEye.x), -(enemyChest.z - myEye.z))
            val desiredPitch = atan2(enemyChest.y - myEye.y, hypot(enemyChest.x - myEye.x, enemyChest.z - myEye.z))
            val turnSpd = 2.4f * ai.skill * (if (ai.react > 0f) 0.25f else 1f)
            bot.yaw += wrapAngle(desiredYaw - bot.yaw).coerceIn(-turnSpd * dt, turnSpd * dt)
            bot.pitch += (desiredPitch - bot.pitch).coerceIn(-turnSpd * dt, turnSpd * dt)

            val optDist = when {
                wStat?.isMelee == true -> 1.6f
                wStat?.cat == "Pompe" -> 6f
                wStat?.cat == "Pistolet" -> 11f
                wStat?.cat == "Mitraillette" -> 12f
                wStat?.isSniper == true -> 34f
                wStat?.isRocket == true -> 20f
                else -> 16f
            }

            val gx = tx / dist; val gz = tz / dist
            val sx = -gz; val sz = gx
            ai.strafeT -= dt
            if (ai.strafeT <= 0f) {
                ai.strafe *= -1f
                ai.strafeT = randRange(0.8f, 2.5f)
            }
            val forwardMove = when {
                wStat?.isMelee == true -> 1f
                dist > optDist + 4f -> 1f
                dist < optDist - 4f -> -1f
                else -> 0f
            }
            val strafeWeight = if (wStat?.isMelee == true) 0.3f else 0.8f
            moveX = gx * forwardMove + sx * ai.strafe * strafeWeight
            moveZ = gz * forwardMove + sz * ai.strafe * strafeWeight

            val hasLos = world.los(myEye, enemyChest)
            if (!hasLos && sim.timeSec - ai.seenT > 0.4f) {
                val pMove = followPath(bot, dt)
                if (pMove != null) {
                    moveX = pMove.first; moveZ = pMove.second
                } else {
                    ai.goal = target.pos.clone()
                }
            }

            val steered = steerAroundObstacles(bot, ai, world, moveX, moveZ)
            moveX = steered.first; moveZ = steered.second

            ai.crouchT -= dt
            if (ai.crouchT <= 0f) {
                ai.crouchT = randRange(1.2f, 3.4f)
                val wantCrouch = (dist > 16f && Math.random() < 0.55) || (wStat?.isSniper == true && Math.random() < 0.7)
                bot.stance = if (wantCrouch) 1 else 0
                bot.height = if (bot.stance == 1) 1.15f else 1.75f
            }

            ai.react = max(0f, ai.react - dt)
            val aimAligned = abs(wrapAngle(desiredYaw - bot.yaw)) < 0.12f && abs(desiredPitch - bot.pitch) < 0.14f
            val rangeLimit = if (wStat?.isSniper == true) 90f else 55f
            val canShoot = aimAligned && ai.react <= 0f && hasLos && dist < rangeLimit

            ai.nadeT -= dt
            if (bot.nades.isNotEmpty() && ai.nadeT <= 0f && dist in 8f..22f && hasLos) {
                ai.nadeT = randRange(8f, 16f)
                sim.throwGrenade(bot, randRange(0f, 0.25f))
            }

            bot.ads = lerpF(bot.ads, if (canShoot && dist > 10f && wStat?.isMelee != true) 1f else 0f, min(1f, dt * 6f))

            if (wStat != null) {
                if (wStat.isMelee) {
                    if (dist < 2.3f && bot.fireCd <= 0f) sim.fireWeapon(bot)
                } else if (canShoot && bot.reloadT < 0f) {
                    if (ai.rest > 0f) {
                        ai.rest -= dt
                    } else if (bot.fireCd <= 0f) {
                        val spreadErr = (ai.aimErr * (if (bot.stance == 1) 0.7f else 1f))
                        val fDir = forwardDir(
                            bot.yaw + randRange(-spreadErr, spreadErr),
                            bot.pitch + randRange(-spreadErr, spreadErr)
                        )
                        sim.fireWeapon(bot, overrideDir = fDir)
                        ai.burst++
                        val maxBurst = if (wStat.auto) (4 + (ai.skill * 5).toInt()) else 2
                        if (ai.burst >= maxBurst) {
                            ai.burst = 0f
                            ai.rest = randRange(0.22f, 0.55f) / ai.skill
                        }
                    }
                }
            }
        } else {
            // Roam / Loot / Objective (including Flag Carrier Priority)
            if (!carryingFlag) ai.tgtId = -1
            bot.ads = lerpF(bot.ads, 0f, min(1f, dt * 6f))
            if (bot.stance != 0) {
                bot.stance = 0; bot.height = 1.75f
            }

            // Flag carrier opportunistically shoots nearby threat while sprinting to base
            if (carryingFlag && target != null && sim.timeSec - ai.seenT < 1.2f && wStat != null && !wStat.isMelee) {
                val myEye = bot.eyePos()
                val enemyChest = target.chestPos()
                if (bot.pos.dist(target.pos) < 28f && world.los(myEye, enemyChest) && bot.fireCd <= 0f && bot.reloadT < 0f) {
                    val fDir = enemyChest.sub(myEye).normalize()
                    sim.fireWeapon(bot, overrideDir = fDir)
                }
            }

            val pMove = followPath(bot, dt)
            if (pMove != null) {
                val steered = steerAroundObstacles(bot, ai, world, pMove.first, pMove.second)
                moveX = steered.first; moveZ = steered.second
                if (hypot(moveX, moveZ) > 0.05f) {
                    val lookYaw = atan2(-moveX, -moveZ)
                    bot.yaw += wrapAngle(lookYaw - bot.yaw).coerceIn(-4f * dt, 4f * dt)
                    bot.pitch = lerpF(bot.pitch, 0f, dt * 4f)
                }
                wantSprint = carryingFlag || ai.state == "zone" || ai.state == "flag" || bot.pos.distXZ(ai.goal ?: bot.pos) > 10f
            } else if (carryingFlag) {
                val myBase = sim.bases.firstOrNull { it.team == bot.team }
                if (myBase != null) {
                    val dx = myBase.pos.x - bot.pos.x
                    val dz = myBase.pos.z - bot.pos.z
                    val d = hypot(dx, dz).coerceAtLeast(0.01f)
                    val steered = steerAroundObstacles(bot, ai, world, dx / d, dz / d)
                    moveX = steered.first; moveZ = steered.second
                    wantSprint = true
                }
            } else {
                ai.goalT = 0f
            }

            // Stuck recovery: preserve flag-carrier destination, jump/jetpack & detour instead of looping
            ai.stuckT += dt
            if (ai.stuckT > 0.85f) {
                if (bot.pos.distXZ(ai.stuckPos) < 0.55f) {
                    ai.jumpReq = true
                    if (!bot.jetEmptyLock && bot.jetFuel > 0.25f) {
                        ai.jetBoostT = 1.05f
                    }
                    ai.avoidDir = if (ai.avoidDir >= 0f) -1f else 1f
                    ai.avoidT = 0.85f
                    ai.path = null
                    ai.repath = 0f
                    if (!carryingFlag) {
                        ai.goal = if (undergroundOnlyMode) world.randomWalkUnderground() else world.randomWalkSurface()
                        ai.goalT = randRange(4f, 8f)
                    }
                }
                ai.stuckPos.copy(bot.pos)
                ai.stuckT = 0f
            }
        }

        // Bot double-jump + jetpack propulsion to climb ledges, jump obstacles or escape
        val targetWp = ai.path?.getOrNull(ai.pi) ?: ai.goal
        val climbNeeded = targetWp != null && targetWp.y > bot.pos.y + 1.35f && bot.pos.distXZ(targetWp) < 7f
        if (climbNeeded && bot.ground) {
            ai.jumpReq = true
            if (!bot.jetEmptyLock && bot.jetFuel > 0.22f) ai.jetBoostT = 0.95f
        }
        if ((ai.jetBoostT > 0f || climbNeeded) && !bot.ground && !bot.jetEmptyLock && bot.jetFuel > 0.04f) {
            if (bot.airJumpCount == 0) {
                bot.airJumpCount = 1
                bot.vel.y = max(bot.vel.y, 6.6f)
            }
            bot.jetArmed = true
            bot.jet = true
            bot.jetFuel = max(0f, bot.jetFuel - dt * 0.34f)
            if (bot.jetFuel <= 0.02f) {
                bot.jetFuel = 0f
                bot.jet = false
                bot.jetArmed = false
                bot.jetEmptyLock = true
                ai.jetBoostT = 0f
            } else {
                bot.vel.y = lerpF(bot.vel.y, 6.8f, dt * 7f)
            }
        } else {
            bot.jet = false
            bot.jetArmed = false
        }

        val lStats = GameCatalog.levelStats(bot.level)
        val canSprint = wantSprint && bot.stamina > 0.08f * bot.maxStamina
        val speed = when {
            bot.stance == 1 -> 2.7f * (lStats.walkSpeed / 4.9f)
            canSprint -> lStats.sprintSpeed
            else -> lStats.walkSpeed
        }
        bot.sprint = canSprint
        sim.moveGroundFighter(bot, moveX, moveZ, speed, ai.jumpReq, dt)
    }

    private fun steerAroundObstacles(
        bot: Fighter,
        ai: BotAiState,
        world: WorldCollider,
        rawX: Float,
        rawZ: Float
    ): Pair<Float, Float> {
        val len = hypot(rawX, rawZ)
        if (len < 0.01f) return 0f to 0f
        val dx = rawX / len
        val dz = rawZ / len

        val waistBlocked = world.ray(bot.pos.x, bot.pos.y + 0.55f, bot.pos.z, dx, 0f, dz, 1.45f) != null
        val chestBlocked = world.ray(bot.pos.x, bot.pos.y + 1.25f, bot.pos.z, dx, 0f, dz, 1.45f) != null
        if (!waistBlocked && !chestBlocked) {
            if (ai.avoidT <= 0f) return dx to dz
            // Blend briefly out of detour once clear
            val sx = -dz * ai.avoidDir; val sz = dx * ai.avoidDir
            val bx = dx * 0.72f + sx * 0.28f; val bz = dz * 0.72f + sz * 0.28f
            val bl = hypot(bx, bz).coerceAtLeast(0.01f)
            return (bx / bl) to (bz / bl)
        }

        // Low waist obstacle with clear upper path -> jump cleanly over it
        if (waistBlocked && !chestBlocked && bot.ground) {
            ai.jumpReq = true
            return dx to dz
        }

        // Tall obstacle: use jetpack if climbable height is clear or test multi-angle feelers
        val overClear = world.ray(bot.pos.x, bot.pos.y + 2.4f, bot.pos.z, dx, 0f, dz, 1.9f) == null
        if (overClear && !bot.jetEmptyLock && bot.jetFuel > 0.35f) {
            if (bot.ground) ai.jumpReq = true
            ai.jetBoostT = max(ai.jetBoostT, 0.75f)
        }

        val angles = floatArrayOf(0.65f, -0.65f, 1.15f, -1.15f, 1.7f, -1.7f, 2.3f, -2.3f)
        val baseBias = if (ai.avoidT > 0f && ai.avoidDir != 0f) ai.avoidDir else 1f
        val ordered = angles.sortedBy { ang -> if (ang * baseBias > 0f) 0f else 1f }
        for (ang in ordered) {
            val c = cos(ang); val s = sin(ang)
            val rx = dx * c - dz * s
            val rz = dx * s + dz * c
            val wHit = world.ray(bot.pos.x, bot.pos.y + 0.55f, bot.pos.z, rx, 0f, rz, 1.8f)
            val cHit = world.ray(bot.pos.x, bot.pos.y + 1.25f, bot.pos.z, rx, 0f, rz, 1.8f)
            if (wHit == null && cHit == null) {
                ai.avoidDir = if (ang >= 0f) 1f else -1f
                ai.avoidT = 0.55f
                return rx to rz
            }
        }
        // Fallback perpendicular strafe + jump/jetpack escape
        ai.avoidDir = if (ai.avoidDir >= 0f) -1f else 1f
        ai.avoidT = 0.6f
        if (bot.ground) ai.jumpReq = true
        return (-dz * ai.avoidDir) to (dx * ai.avoidDir)
    }

    private fun scanEnemies(bot: Fighter, sim: GameSimulation, world: WorldCollider) {
        val ai = bot.ai ?: return
        val myEye = bot.eyePos()
        var bestTarget: Fighter? = null
        var bestDist = Float.MAX_VALUE
        val maxSight = if (ai.skill > 1f) 70f else 60f

        for (other in sim.fighters) {
            if (other.id == bot.id || !other.alive || other.team == bot.team || other.mode == "plane") continue
            val d = other.pos.dist(bot.pos)
            if (d > maxSight) continue
            if (d > 14f) {
                val angleTo = atan2(-(other.pos.x - bot.pos.x), -(other.pos.z - bot.pos.z))
                if (abs(wrapAngle(angleTo - bot.yaw)) > 1.25f) continue
            }
            if (d < bestDist && world.los(myEye, other.chestPos())) {
                val blockedBySmoke = sim.clouds.any { cl ->
                    cl.typeId == 1 && (cl.pos.dist(other.pos) < cl.radius || cl.pos.dist(bot.pos) < cl.radius)
                }
                if (!blockedBySmoke) {
                    bestTarget = other
                    bestDist = d
                }
            }
        }

        if (bestTarget != null) {
            if (ai.tgtId != bestTarget.id) {
                ai.react = randRange(0.45f, 1.0f) / ai.skill
            }
            ai.tgtId = bestTarget.id
            ai.seenT = sim.timeSec
            ai.lastSeenPos = bestTarget.pos.clone()
        } else if (bot.lastAttackerId >= 0 && sim.timeSec - bot.lastAttackerT < 2f) {
            val att = sim.fighters.firstOrNull { it.id == bot.lastAttackerId && it.alive && it.mode != "plane" }
            if (att != null && ai.tgtId < 0) {
                ai.lastSeenPos = att.pos.clone()
                ai.state = "search"
                ai.goal = att.pos.clone()
                ai.path = null
            }
        }
    }

    private fun chooseRoamOrObjectiveGoal(bot: Fighter, sim: GameSimulation, world: WorldCollider) {
        val ai = bot.ai ?: return
        if (ai.goal != null && ai.goalT > 0f) return

        // CTF / Flag / Domination priority
        if (sim.matchCfg.teamMode == 1 && sim.matchCfg.teamRule > 0 && sim.flags.isNotEmpty()) {
            if (bot.carryingFlagId >= 0) {
                sim.bases.firstOrNull { it.team == bot.team }?.let { myBase ->
                    ai.goal = myBase.pos.clone(); ai.state = "flag"; ai.path = null; ai.pi = 0; ai.goalT = 5f
                    return
                }
            } else {
                val targetFlag = sim.flags
                    .filter { it.state != "scored" && it.state != "stolen_scored" && (sim.matchCfg.teamRule != 3 || it.homeTeam != bot.team) && (sim.matchCfg.teamRule != 2 || it.owner != bot.team) }
                    .minByOrNull { it.pos.dist(bot.pos) }
                if (targetFlag != null) {
                    ai.goal = targetFlag.pos.clone(); ai.state = "flag"; ai.path = null; ai.pi = 0; ai.goalT = 4.5f
                    return
                }
            }
        }

        // Storm zone priority
        if (sim.zone.active && hypot(bot.pos.x - sim.zone.center.x, bot.pos.z - sim.zone.center.z) > sim.zone.r - 3f) {
            ai.goal = Vec3(sim.zone.center.x + randRange(-8f, 8f), bot.pos.y, sim.zone.center.z + randRange(-8f, 8f))
            ai.state = "zone"; ai.path = null; ai.pi = 0; ai.goalT = 6f
            return
        }

        val needUpgrade = bot.inv[1] == null || (bot.activeWeaponStat()?.dmg ?: 0f) < 17f
        val bestLoot = sim.loot.filter {
            (it.kind == "w" && needUpgrade) || (it.kind == "hp" && bot.hp < 80f) || (it.kind == "sh" && bot.shield < 40f)
        }.minByOrNull { it.pos.dist(bot.pos) }
        if (bestLoot != null && (needUpgrade || Math.random() < 0.5)) {
            ai.goal = bestLoot.pos.clone(); ai.state = "loot"; ai.path = null; ai.pi = 0; ai.goalT = 6f
            return
        }

        val nearChest = sim.chests.filter { !it.open }.minByOrNull { it.pos.dist(bot.pos) }
        if (nearChest != null && (needUpgrade || Math.random() < 0.55)) {
            ai.goal = nearChest.pos.clone(); ai.wantChestIdx = nearChest.id; ai.state = "loot"; ai.path = null; ai.pi = 0; ai.goalT = 7f
            return
        }

        val enemies = sim.fighters.filter { it.alive && it.team != bot.team && it.mode == "normal" }
        if (enemies.isNotEmpty() && Math.random() < 0.7) {
            val pick = enemies[(Math.random() * enemies.size).toInt().coerceIn(0, enemies.lastIndex)]
            ai.goal = pick.pos.clone(); ai.state = "hunt"; ai.path = null; ai.pi = 0; ai.goalT = randRange(5f, 10f)
        } else {
            ai.goal = if (undergroundOnlyMode) world.randomWalkUnderground() else world.randomWalkSurface()
            ai.state = "roam"; ai.path = null; ai.pi = 0; ai.goalT = randRange(6f, 11f)
        }
    }

    private fun checkNearbyInteractions(bot: Fighter, sim: GameSimulation) {
        val chest = sim.chests.firstOrNull { !it.open && it.pos.dist(bot.pos) < 2.6f }
        if (chest != null) {
            sim.openChest(chest, bot)
        }
        val nearLoot = sim.loot.firstOrNull { it.pos.dist(bot.pos) < 2.2f }
        if (nearLoot != null) {
            sim.pickupLoot(bot, nearLoot)
        }
    }

    private fun followPath(bot: Fighter, dt: Float): Pair<Float, Float>? {
        val ai = bot.ai ?: return null
        val goal = ai.goal ?: return null
        val world = returnPathWorld()
        if (ai.path == null || ai.repath <= 0f || ai.pi >= (ai.path?.size ?: 0)) {
            ai.path = world?.path(bot.pos, goal) ?: listOf(goal)
            ai.pi = 0
            ai.repath = randRange(2.0f, 3.8f)
        }
        val p = ai.path ?: return null
        if (ai.pi >= p.size) return null
        val wp = p[ai.pi]
        val dx = wp.x - bot.pos.x
        val dz = wp.z - bot.pos.z
        val d = hypot(dx, dz)
        if (d < 0.9f || (d < 1.6f && abs(wp.y - bot.pos.y) > 1.4f)) {
            ai.pi++
            if (ai.pi >= p.size) return null
            val next = p[ai.pi]
            val ndx = next.x - bot.pos.x
            val ndz = next.z - bot.pos.z
            val nd = hypot(ndx, ndz).coerceAtLeast(0.01f)
            return (ndx / nd) to (ndz / nd)
        }
        return (dx / d) to (dz / d)
    }

    @Volatile
    private var currentWorldRef: WorldCollider? = null
    @Volatile
    private var undergroundOnlyMode: Boolean = false
    fun bindWorld(world: WorldCollider?, undergroundOnly: Boolean = false) {
        currentWorldRef = world
        undergroundOnlyMode = undergroundOnly
    }
    private fun returnPathWorld(): WorldCollider? = currentWorldRef

    private fun randRange(min: Float, max: Float): Float = min + Math.random().toFloat() * (max - min)
}
