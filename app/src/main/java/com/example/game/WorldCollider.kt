package com.example.game

import android.content.res.AssetManager
import android.util.Base64
import com.example.math.Vec3
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

data class RayHit(val d: Float, val point: Vec3, val normal: Vec3)
data class CollideResult(val ground: Boolean, val dx: Float, val dy: Float, val dz: Float)

class WorldCollider(
    val triangles: FloatArray,
    navJsonText: String,
    val waterTriangles: FloatArray = FloatArray(0)
) {
    val x0: Float
    val z0: Float
    val w: Int
    val h: Int
    val heights: FloatArray
    val flags: ByteArray
    val walkableCells: IntArray
    val minBound: FloatArray
    val maxBound: FloatArray
    val limX0: Float
    val limX1: Float
    val limZ0: Float
    val limZ1: Float

    // Uniform 2D spatial hash grid (XZ) for fast raycast & capsule collision
    private val cellSize = 4f
    private val gx0: Float
    private val gz0: Float
    private val gw: Int
    private val gh: Int
    private val cellTris: Array<IntArray>
    private val triCount = triangles.size / 9

    init {
        val j = JSONObject(navJsonText)
        x0 = j.getDouble("x0").toFloat()
        z0 = j.getDouble("z0").toFloat()
        w = j.getInt("w")
        h = j.getInt("h")

        val hBytes = Base64.decode(j.getString("h20"), Base64.DEFAULT)
        val hb = ByteBuffer.wrap(hBytes).order(ByteOrder.LITTLE_ENDIAN)
        heights = FloatArray(w * h) { (hb.getShort(it * 2).toInt()) / 20f }
        flags = Base64.decode(j.getString("fl"), Base64.DEFAULT)

        val walkList = ArrayList<Int>(w * h / 2)
        for (i in 0 until w * h) {
            if ((flags[i].toInt() and 1) != 0) walkList.add(i)
        }
        walkableCells = walkList.toIntArray()

        val bounds = j.getJSONObject("bounds")
        val mn = bounds.getJSONArray("min")
        val mx = bounds.getJSONArray("max")
        minBound = floatArrayOf(mn.getDouble(0).toFloat(), mn.getDouble(1).toFloat(), mn.getDouble(2).toFloat())
        maxBound = floatArrayOf(mx.getDouble(0).toFloat(), mx.getDouble(1).toFloat(), mx.getDouble(2).toFloat())
        limX0 = minBound[0] + 1.2f
        limX1 = maxBound[0] - 1.2f
        limZ0 = minBound[2] + 1.2f
        limZ1 = maxBound[2] - 1.2f

        gx0 = minBound[0] - 4f
        gz0 = minBound[2] - 4f
        gw = ceil((maxBound[0] - minBound[0] + 8f) / cellSize).toInt().coerceAtLeast(1)
        gh = ceil((maxBound[2] - minBound[2] + 8f) / cellSize).toInt().coerceAtLeast(1)

        val buckets = Array(gw * gh) { ArrayList<Int>() }
        for (t in 0 until triCount) {
            val o = t * 9
            val minX = min(triangles[o], min(triangles[o + 3], triangles[o + 6]))
            val maxX = max(triangles[o], max(triangles[o + 3], triangles[o + 6]))
            val minZ = min(triangles[o + 2], min(triangles[o + 5], triangles[o + 8]))
            val maxZ = max(triangles[o + 2], max(triangles[o + 5], triangles[o + 8]))
            val ix0 = floor((minX - gx0) / cellSize).toInt().coerceIn(0, gw - 1)
            val ix1 = floor((maxX - gx0) / cellSize).toInt().coerceIn(0, gw - 1)
            val iz0 = floor((minZ - gz0) / cellSize).toInt().coerceIn(0, gh - 1)
            val iz1 = floor((maxZ - gz0) / cellSize).toInt().coerceIn(0, gh - 1)
            for (iz in iz0..iz1) {
                for (ix in ix0..ix1) {
                    buckets[iz * gw + ix].add(t)
                }
            }
        }
        cellTris = Array(gw * gh) { buckets[it].toIntArray() }
    }

    fun center(): Vec3 = Vec3(
        (minBound[0] + maxBound[0]) * 0.5f,
        0f,
        (minBound[2] + maxBound[2]) * 0.5f
    )

    fun clampBounds(p: Vec3) {
        p.x = p.x.coerceIn(limX0, limX1)
        p.z = p.z.coerceIn(limZ0, limZ1)
    }

    fun ray(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float, maxDist: Float): RayHit? {
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len < 1e-6f) return null
        val nx = dx / len; val ny = dy / len; val nz = dz / len

        val ex = ox + nx * maxDist
        val ez = oz + nz * maxDist
        val steps = ceil(hypot(ex - ox, ez - oz) / (cellSize * 0.5f)).toInt().coerceIn(1, 80)

        var bestT = maxDist
        var hit = false
        var bestNx = 0f; var bestNy = 1f; var bestNz = 0f
        val visited = HashSet<Int>()

        for (s in 0..steps) {
            val f = s.toFloat() / steps
            val sx = ox + (ex - ox) * f
            val sz = oz + (ez - oz) * f
            val cx = floor((sx - gx0) / cellSize).toInt().coerceIn(0, gw - 1)
            val cz = floor((sz - gz0) / cellSize).toInt().coerceIn(0, gh - 1)
            val list = cellTris[cz * gw + cx]
            for (tIdx in list) {
                if (!visited.add(tIdx)) continue
                val t = rayTriangle(ox, oy, oz, nx, ny, nz, tIdx, bestT)
                if (t != null && t.d < bestT) {
                    bestT = t.d
                    bestNx = t.normal.x; bestNy = t.normal.y; bestNz = t.normal.z
                    hit = true
                }
            }
        }
        return if (hit) {
            RayHit(bestT, Vec3(ox + nx * bestT, oy + ny * bestT, oz + nz * bestT), Vec3(bestNx, bestNy, bestNz))
        } else null
    }

    private fun rayTriangle(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        triIdx: Int, maxD: Float
    ): RayHit? {
        val o = triIdx * 9
        val ax = triangles[o]; val ay = triangles[o + 1]; val az = triangles[o + 2]
        val e1x = triangles[o + 3] - ax; val e1y = triangles[o + 4] - ay; val e1z = triangles[o + 5] - az
        val e2x = triangles[o + 6] - ax; val e2y = triangles[o + 7] - ay; val e2z = triangles[o + 8] - az

        val px = dy * e2z - dz * e2y
        val py = dz * e2x - dx * e2z
        val pz = dx * e2y - dy * e2x
        val det = e1x * px + e1y * py + e1z * pz
        if (abs(det) < 1e-6f) return null
        val invDet = 1f / det

        val tx = ox - ax; val ty = oy - ay; val tz = oz - az
        val u = (tx * px + ty * py + tz * pz) * invDet
        if (u < 0f || u > 1f) return null

        val qx = ty * e1z - tz * e1y
        val qy = tz * e1x - tx * e1z
        val qz = tx * e1y - ty * e1x
        val v = (dx * qx + dy * qy + dz * qz) * invDet
        if (v < 0f || u + v > 1f) return null

        val dist = (e2x * qx + e2y * qy + e2z * qz) * invDet
        if (dist < 0.001f || dist > maxD) return null

        var nmx = e1y * e2z - e1z * e2y
        var nmy = e1z * e2x - e1x * e2z
        var nmz = e1x * e2y - e1y * e2x
        val nl = sqrt(nmx * nmx + nmy * nmy + nmz * nmz).coerceAtLeast(1e-6f)
        nmx /= nl; nmy /= nl; nmz /= nl
        if (nmx * dx + nmy * dy + nmz * dz > 0f) {
            nmx = -nmx; nmy = -nmy; nmz = -nmz
        }
        return RayHit(dist, Vec3(ox + dx * dist, oy + dy * dist, oz + dz * dist), Vec3(nmx, nmy, nmz))
    }

    fun groundY(x: Float, z: Float, startY: Float = 8f, maxDist: Float = 30f): Float? {
        val cx = floor((x - gx0) / cellSize).toInt().coerceIn(0, gw - 1)
        val cz = floor((z - gz0) / cellSize).toInt().coerceIn(0, gh - 1)
        val list = cellTris[cz * gw + cx]
        var bestD = maxDist
        var hitY: Float? = null
        for (tIdx in list) {
            val t = rayTriangle(x, startY, z, 0f, -1f, 0f, tIdx, bestD)
            if (t != null && t.d < bestD) {
                bestD = t.d
                hitY = t.point.y
            }
        }
        return hitY
    }

    fun waterSurfaceY(x: Float, z: Float, footY: Float): Float? {
        val wCount = waterTriangles.size / 9
        if (wCount == 0) return null
        val startY = footY + 2.2f
        var bestY: Float? = null
        for (wi in 0 until wCount) {
            val o = wi * 9
            val ax = waterTriangles[o]; val ay = waterTriangles[o + 1]; val az = waterTriangles[o + 2]
            val bx = waterTriangles[o + 3]; val by = waterTriangles[o + 4]; val bz = waterTriangles[o + 5]
            val cx = waterTriangles[o + 6]; val cy = waterTriangles[o + 7]; val cz = waterTriangles[o + 8]
            val minX = min(ax, min(bx, cx)) - 0.05f
            val maxX = max(ax, max(bx, cx)) + 0.05f
            if (x < minX || x > maxX) continue
            val minZ = min(az, min(bz, cz)) - 0.05f
            val maxZ = max(az, max(bz, cz)) + 0.05f
            if (z < minZ || z > maxZ) continue
            val v0x = cx - ax; val v0z = cz - az
            val v1x = bx - ax; val v1z = bz - az
            val v2x = x - ax; val v2z = z - az
            val dot00 = v0x * v0x + v0z * v0z
            val dot01 = v0x * v1x + v0z * v1z
            val dot02 = v0x * v2x + v0z * v2z
            val dot11 = v1x * v1x + v1z * v1z
            val dot12 = v1x * v2x + v1z * v2z
            val denom = dot00 * dot11 - dot01 * dot01
            if (abs(denom) < 1e-6f) continue
            val inv = 1f / denom
            val u = (dot11 * dot02 - dot01 * dot12) * inv
            val v = (dot00 * dot12 - dot01 * dot02) * inv
            if (u >= -0.02f && v >= -0.02f && (u + v) <= 1.04f) {
                val hy = ay + u * (cy - ay) + v * (by - ay)
                if (hy <= startY && hy >= footY - 0.8f && (bestY == null || hy > bestY)) {
                    bestY = hy
                }
            }
        }
        return bestY
    }

    fun los(a: Vec3, b: Vec3): Boolean {
        val dx = b.x - a.x; val dy = b.y - a.y; val dz = b.z - a.z
        val d = sqrt(dx * dx + dy * dy + dz * dz)
        if (d < 0.05f) return true
        return ray(a.x, a.y, a.z, dx / d, dy / d, dz / d, d - 0.12f) == null
    }

    fun collide(pos: Vec3, radius: Float, height: Float): CollideResult {
        var sx = pos.x; var sy = pos.y + radius; var sz = pos.z
        var ex = pos.x; var ey = pos.y + height - radius; var ez = pos.z

        val ix0 = floor((pos.x - radius - 0.2f - gx0) / cellSize).toInt().coerceIn(0, gw - 1)
        val ix1 = floor((pos.x + radius + 0.2f - gx0) / cellSize).toInt().coerceIn(0, gw - 1)
        val iz0 = floor((pos.z - radius - 0.2f - gz0) / cellSize).toInt().coerceIn(0, gh - 1)
        val iz1 = floor((pos.z + radius + 0.2f - gz0) / cellSize).toInt().coerceIn(0, gh - 1)

        val visited = HashSet<Int>()
        val triCandidates = ArrayList<Int>()
        for (iz in iz0..iz1) {
            for (ix in ix0..ix1) {
                for (t in cellTris[iz * gw + ix]) {
                    if (visited.add(t)) triCandidates.add(t)
                }
            }
        }

        val minY = pos.y - 0.25f
        val maxY = pos.y + height + 0.25f
        val segClosest = Vec3()
        val triClosest = Vec3()
        val push = Vec3()

        for (iter in 0 until 2) {
            for (tIdx in triCandidates) {
                val o = tIdx * 9
                val tyMax = max(triangles[o + 1], max(triangles[o + 4], triangles[o + 7]))
                val tyMin = min(triangles[o + 1], min(triangles[o + 4], triangles[o + 7]))
                if (tyMax < minY || tyMin > maxY) continue

                val dist = closestSegmentTriangle(
                    sx, sy, sz, ex, ey, ez,
                    triangles[o], triangles[o + 1], triangles[o + 2],
                    triangles[o + 3], triangles[o + 4], triangles[o + 5],
                    triangles[o + 6], triangles[o + 7], triangles[o + 8],
                    segClosest, triClosest
                )
                if (dist < radius) {
                    val pen = radius - dist
                    if (dist < 1e-4f) {
                        push.set(0f, 1f, 0f)
                    } else {
                        push.set(segClosest.x - triClosest.x, segClosest.y - triClosest.y, segClosest.z - triClosest.z).normalize()
                    }
                    sx += push.x * pen; sy += push.y * pen; sz += push.z * pen
                    ex += push.x * pen; ey += push.y * pen; ez += push.z * pen
                }
            }
        }

        val ny = sy - radius
        val dy = ny - pos.y
        val dx = sx - pos.x
        val dz = sz - pos.z
        pos.set(sx, ny, sz)
        return CollideResult(dy > 1e-4f, dx, dy, dz)
    }

    private fun closestSegmentTriangle(
        sx: Float, sy: Float, sz: Float, ex: Float, ey: Float, ez: Float,
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        outSeg: Vec3, outTri: Vec3
    ): Float {
        var bestD2 = Float.MAX_VALUE
        val candT = FloatArray(5) { it / 4f }
        val tp = Vec3()
        for (f in candT) {
            val px = sx + (ex - sx) * f
            val py = sy + (ey - sy) * f
            val pz = sz + (ez - sz) * f
            closestPointOnTriangle(px, py, pz, ax, ay, az, bx, by, bz, cx, cy, cz, tp)
            val ddx = px - tp.x; val ddy = py - tp.y; val ddz = pz - tp.z
            val d2 = ddx * ddx + ddy * ddy + ddz * ddz
            if (d2 < bestD2) {
                bestD2 = d2
                outSeg.set(px, py, pz)
                outTri.copy(tp)
            }
        }
        // Refine along segment toward plane projection
        return sqrt(bestD2)
    }

    private fun closestPointOnTriangle(
        px: Float, py: Float, pz: Float,
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        cx: Float, cy: Float, cz: Float,
        out: Vec3
    ) {
        val abx = bx - ax; val aby = by - ay; val abz = bz - az
        val acx = cx - ax; val acy = cy - ay; val acz = cz - az
        val apx = px - ax; val apy = py - ay; val apz = pz - az
        val d1 = abx * apx + aby * apy + abz * apz
        val d2 = acx * apx + acy * apy + acz * apz
        if (d1 <= 0f && d2 <= 0f) { out.set(ax, ay, az); return }

        val bpx = px - bx; val bpy = py - by; val bpz = pz - bz
        val d3 = abx * bpx + aby * bpy + abz * bpz
        val d4 = acx * bpx + acy * bpy + acz * bpz
        if (d3 >= 0f && d4 <= d3) { out.set(bx, by, bz); return }

        val vc = d1 * d4 - d3 * d2
        if (vc <= 0f && d1 >= 0f && d3 <= 0f) {
            val v = d1 / (d1 - d3)
            out.set(ax + abx * v, ay + aby * v, az + abz * v); return
        }

        val cpx = px - cx; val cpy = py - cy; val cpz = pz - cz
        val d5 = abx * cpx + aby * cpy + abz * cpz
        val d6 = acx * cpx + acy * cpy + acz * cpz
        if (d6 >= 0f && d5 <= d6) { out.set(cx, cy, cz); return }

        val vb = d5 * d2 - d1 * d6
        if (vb <= 0f && d2 >= 0f && d6 <= 0f) {
            val w = d2 / (d2 - d6)
            out.set(ax + acx * w, ay + acy * w, az + acz * w); return
        }

        val va = d3 * d6 - d5 * d4
        if (va <= 0f && (d4 - d3) >= 0f && (d5 - d6) >= 0f) {
            val w = (d4 - d3) / ((d4 - d3) + (d5 - d6))
            out.set(bx + (cx - bx) * w, by + (cy - by) * w, bz + (cz - bz) * w); return
        }

        val denom = 1f / (va + vb + vc)
        val v = vb * denom
        val w = vc * denom
        out.set(ax + abx * v + acx * w, ay + aby * v + acy * w, az + abz * v + acz * w)
    }

    // NavGrid methods matching original game logic
    fun walkable(i: Int, j: Int): Boolean {
        if (i < 0 || j < 0 || i >= w || j >= h) return false
        return (flags[j * w + i].toInt() and 1) != 0
    }

    fun edgeOK(i0: Int, j0: Int, i1: Int, j1: Int): Boolean {
        if (!walkable(i1, j1)) return false
        val o = j0 * w + i0; val a = j1 * w + i1
        if (abs(heights[o] - heights[a]) > 0.6f) return false
        val ci = i1 - i0; val cj = j1 - j0
        val fo = flags[o].toInt() and 0xFF
        val fa = flags[a].toInt() and 0xFF
        if ((ci > 0 && (fo and 2) != 0) || (ci < 0 && (fo and 4) != 0) ||
            (cj > 0 && (fo and 8) != 0) || (cj < 0 && (fo and 16) != 0) ||
            (ci < 0 && (fa and 2) != 0) || (ci > 0 && (fa and 4) != 0) ||
            (cj < 0 && (fa and 8) != 0) || (cj > 0 && (fa and 16) != 0)
        ) return false
        if (ci != 0 && cj != 0) {
            if (!walkable(i1, j0) || !walkable(i0, j1)) return false
            if (!edgeOK(i0, j0, i1, j0) || !edgeOK(i0, j0, i0, j1)) return false
        }
        return true
    }

    fun cellPos(i: Int, j: Int): Vec3 = Vec3(x0 + i + 0.5f, heights[j * w + i], z0 + j + 0.5f)

    private fun randFloat(rng: java.util.Random?): Float = rng?.nextFloat() ?: Math.random().toFloat()

    fun randomWalk(rng: java.util.Random? = null): Vec3 {
        if (walkableCells.isEmpty()) return Vec3(0f, 1f, 0f)
        val idx = walkableCells[(randFloat(rng) * walkableCells.size).toInt().coerceIn(0, walkableCells.lastIndex)]
        return cellPos(idx % w, idx / w)
    }

    fun randomWalkSurface(rng: java.util.Random? = null): Vec3 {
        if (walkableCells.isEmpty()) return Vec3(0f, 1f, 0f)
        repeat(16) {
            val idx = walkableCells[(randFloat(rng) * walkableCells.size).toInt().coerceIn(0, walkableCells.lastIndex)]
            val p = cellPos(idx % w, idx / w)
            val gy = groundY(p.x, p.z, 80f, 120f)
            if (gy != null) return Vec3(p.x, gy, p.z)
        }
        val p = randomWalk(rng)
        val gy = groundY(p.x, p.z, 80f, 120f) ?: p.y
        return Vec3(p.x, gy, p.z)
    }

    fun randomWalkUnderground(rng: java.util.Random? = null): Vec3 {
        val candAnchors = arrayOf(
            Vec3(0f, 0f, 0f), Vec3(4f, 0f, 0f), Vec3(-4f, 0f, 0f),
            Vec3(0f, 0f, 6f), Vec3(0f, 0f, -6f), Vec3(8f, 0f, 4f), Vec3(-8f, 0f, -4f)
        )
        repeat(80) {
            val rx = -22f + randFloat(rng) * 44f
            val rz = -22f + randFloat(rng) * 44f
            val fy = groundY(rx, rz, 2.8f, 5.5f)
            val roofY = groundY(rx, rz, 80f, 76.8f)
            if (fy != null && fy in -0.5f..2.2f && roofY != null && roofY > fy + 2.4f) {
                val headClear = groundY(rx, rz, fy + 2.1f, 2.5f)
                if (headClear != null && abs(headClear - fy) < 0.25f) {
                    return Vec3(rx, fy, rz)
                }
            }
        }
        val fb = candAnchors[(randFloat(rng) * candAnchors.size).toInt().coerceIn(0, candAnchors.lastIndex)]
        val gy = groundY(fb.x, fb.z, 2.8f, 5.5f) ?: 0f
        return Vec3(fb.x, gy, fb.z)
    }

    fun generateDistributedChestSpots(
        count: Int,
        undergroundOnly: Boolean,
        rng: java.util.Random? = null
    ): List<Vec3> {
        val spots = ArrayList<Vec3>(count)
        val minSpacing = if (undergroundOnly) 6.5f else 11.5f

        fun farEnough(p: Vec3, minDist: Float): Boolean {
            val md2 = minDist * minDist
            for (s in spots) {
                val dx = s.x - p.x
                val dz = s.z - p.z
                if (dx * dx + dz * dz < md2) return false
            }
            return true
        }

        val xMin = if (undergroundOnly) -22f else limX0
        val xMax = if (undergroundOnly) 22f else limX1
        val zMin = if (undergroundOnly) -22f else limZ0
        val zMax = if (undergroundOnly) 22f else limZ1
        val cols = 4
        val rows = 5
        val secW = (xMax - xMin).coerceAtLeast(4f) / cols
        val secH = (zMax - zMin).coerceAtLeast(4f) / rows

        // Bucket walkable cells per sector for fast surface/indoor sampling
        val sectorCells = Array(cols * rows) { ArrayList<Int>() }
        if (!undergroundOnly && walkableCells.isNotEmpty()) {
            for (cellIdx in walkableCells) {
                val cx = x0 + (cellIdx % w) + 0.5f
                val cz = z0 + (cellIdx / w) + 0.5f
                val si = ((cx - xMin) / secW).toInt().coerceIn(0, cols - 1)
                val sj = ((cz - zMin) / secH).toInt().coerceIn(0, rows - 1)
                sectorCells[sj * cols + si].add(cellIdx)
            }
        }

        val order = (0 until cols * rows).toMutableList()
        for (i in order.lastIndex downTo 1) {
            val j = (randFloat(rng) * (i + 1)).toInt().coerceIn(0, i)
            val tmp = order[i]; order[i] = order[j]; order[j] = tmp
        }

        fun trySampleInSector(secIdx: Int, pass: Int): Vec3? {
            val si = secIdx % cols
            val sj = secIdx / cols
            val sx0 = xMin + si * secW
            val sz0 = zMin + sj * secH
            val cells = sectorCells[secIdx]
            repeat(18) { attempt ->
                if (undergroundOnly) {
                    val rx = sx0 + randFloat(rng) * secW
                    val rz = sz0 + randFloat(rng) * secH
                    val fy = groundY(rx, rz, 2.8f, 5.5f)
                    val roofY = groundY(rx, rz, 80f, 76.8f)
                    if (fy != null && fy in -0.5f..2.2f && roofY != null && roofY > fy + 2.4f) {
                        val headClear = groundY(rx, rz, fy + 2.1f, 2.5f)
                        if (headClear != null && abs(headClear - fy) < 0.25f) {
                            return Vec3(rx, fy, rz)
                        }
                    }
                } else {
                    var px: Float
                    var pz: Float
                    var navY: Float? = null
                    if (cells.isNotEmpty()) {
                        val cIdx = cells[(randFloat(rng) * cells.size).toInt().coerceIn(0, cells.lastIndex)]
                        px = x0 + (cIdx % w) + 0.5f
                        pz = z0 + (cIdx / w) + 0.5f
                        navY = heights[cIdx]
                    } else {
                        px = sx0 + randFloat(rng) * secW
                        pz = sz0 + randFloat(rng) * secH
                    }
                    // Mix indoor/ground nav level and outdoor/elevated top surface
                    val tryIndoor = navY != null && ((attempt + pass) % 3 == 0)
                    val gy = if (tryIndoor) {
                        groundY(px, pz, navY!! + 1.8f, 5f) ?: groundY(px, pz, 80f, 120f)
                    } else {
                        groundY(px, pz, 80f, 120f)
                    }
                    if (gy != null) {
                        val wy = waterSurfaceY(px, pz, gy)
                        val submerged = wy != null && gy < wy - 0.15f
                        if (!submerged) {
                            return Vec3(px, gy, pz)
                        }
                    }
                }
            }
            return null
        }

        // Pass 1: one chest per sector with strict minimum spacing across the whole map
        for (secIdx in order) {
            if (spots.size >= count) break
            val cand = trySampleInSector(secIdx, 0)
            if (cand != null && farEnough(cand, minSpacing)) {
                spots.add(cand)
            }
        }
        // Pass 2: fill any missing slots across sectors with relaxed spacing
        var pass = 1
        while (spots.size < count && pass <= 3) {
            val dist = minSpacing * (1f - pass * 0.2f).coerceAtLeast(0.45f)
            for (secIdx in order) {
                if (spots.size >= count) break
                val cand = trySampleInSector(secIdx, pass)
                if (cand != null && farEnough(cand, dist)) {
                    spots.add(cand)
                }
            }
            pass++
        }
        while (spots.size < count) {
            val fb = if (undergroundOnly) randomWalkUnderground(rng) else randomWalkSurface(rng)
            spots.add(fb)
        }
        return spots
    }

    fun nearestWalk(x: Float, z: Float): Pair<Int, Int>? {
        val ci = floor(x - x0).toInt()
        val cj = floor(z - z0).toInt()
        if (walkable(ci, cj)) return ci to cj
        for (s in 1 until 12) {
            for (r in -s..s) {
                for (c in -s..s) {
                    if (max(abs(r), abs(c)) == s && walkable(ci + c, cj + r)) {
                        return (ci + c) to (cj + r)
                    }
                }
            }
        }
        return null
    }

    fun path(from: Vec3, to: Vec3, maxExpand: Int = 1800): List<Vec3>? {
        val s = nearestWalk(from.x, from.z) ?: return null
        val g = nearestWalk(to.x, to.z) ?: return null
        val start = s.second * w + s.first
        val goal = g.second * w + g.first
        if (start == goal) return listOf(cellPos(g.first, g.second))

        val gScore = HashMap<Int, Float>()
        val parent = HashMap<Int, Int>()
        val heap = ArrayList<Pair<Float, Int>>()
        gScore[start] = 0f
        heap.add(0f to start)

        val dirs = arrayOf(
            1 to 0, -1 to 0, 0 to 1, 0 to -1,
            1 to 1, 1 to -1, -1 to 1, -1 to -1
        )
        var iter = 0
        while (heap.isNotEmpty() && iter++ < maxExpand) {
            // Pop min
            var minIdx = 0
            for (k in 1 until heap.size) {
                if (heap[k].first < heap[minIdx].first) minIdx = k
            }
            val cur = heap[minIdx].second
            heap[minIdx] = heap.last()
            heap.removeAt(heap.lastIndex)

            if (cur == goal) {
                val res = ArrayList<Vec3>()
                var p: Int? = goal
                while (p != null && p != start) {
                    res.add(cellPos(p % w, p / w))
                    p = parent[p]
                }
                res.reverse()
                return res
            }

            val cx = cur % w; val cy = cur / w
            val curG = gScore[cur] ?: continue
            for ((dx, dz) in dirs) {
                val nx = cx + dx; val nz = cy + dz
                if (!edgeOK(cx, cy, nx, nz)) continue
                val nc = nz * w + nx
                val stepCost = if (dx != 0 && dz != 0) 1.414f else 1f
                val tentG = curG + stepCost
                if (tentG < (gScore[nc] ?: Float.MAX_VALUE)) {
                    gScore[nc] = tentG
                    parent[nc] = cur
                    val hdx = abs(nx - g.first); val hdz = abs(nz - g.second)
                    val heur = max(hdx, hdz) + 0.41f * min(hdx, hdz)
                    heap.add((tentG + heur) to nc)
                }
            }
        }
        return null
    }

    companion object {
        fun loadFromAssets(
            assets: AssetManager,
            mapKey: String,
            mapTriangles: FloatArray,
            waterTriangles: FloatArray = FloatArray(0)
        ): WorldCollider {
            val navText = assets.open("maps/$mapKey.nav.json").bufferedReader().use { it.readText() }
            return WorldCollider(mapTriangles, navText, waterTriangles)
        }
    }
}
