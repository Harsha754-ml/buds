package com.harsha.buds.labs.engines

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class GridCell(val x: Int, val y: Int)

data class PathResult(
    val path: List<GridCell>,
    val visited: Set<GridCell>,
    val found: Boolean,
    val cost: Float
)

data class LidarRay(
    val angleRad: Float,
    val distanceCells: Float,
    val hitX: Float,
    val hitY: Float
)

/**
 * Spatial & Robotics simulation engine:
 * - Optimal A* and Dijkstra occupancy-grid pathfinding
 * - Virtual 2D raycast LiDAR
 * - Lightweight patch-matching visual odometry estimator
 */
object SpatialEngine {
    fun findPath(
        width: Int,
        height: Int,
        obstacles: BooleanArray,
        start: GridCell,
        goal: GridCell,
        useAStar: Boolean
    ): PathResult {
        if (start.x !in 0 until width || start.y !in 0 until height ||
            goal.x !in 0 until width || goal.y !in 0 until height ||
            obstacles[start.y * width + start.x] || obstacles[goal.y * width + goal.x]
        ) {
            return PathResult(emptyList(), emptySet(), found = false, cost = 0f)
        }

        data class Node(val cell: GridCell, val f: Float, val g: Float)

        val gScore = HashMap<GridCell, Float>()
        val parent = HashMap<GridCell, GridCell>()
        val visited = LinkedHashSet<GridCell>()
        val pq = PriorityQueue<Node>(compareBy { it.f })

        fun heuristic(a: GridCell, b: GridCell): Float {
            if (!useAStar) return 0f
            val dx = abs(a.x - b.x).toFloat()
            val dy = abs(a.y - b.y).toFloat()
            return sqrt(dx * dx + dy * dy)
        }

        gScore[start] = 0f
        pq.add(Node(start, heuristic(start, goal), 0f))

        val dirs = arrayOf(
            intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1),
            intArrayOf(1, 1), intArrayOf(-1, 1), intArrayOf(1, -1), intArrayOf(-1, -1)
        )

        while (pq.isNotEmpty()) {
            val cur = pq.poll() ?: break
            if (!visited.add(cur.cell)) continue
            if (cur.cell == goal) {
                val path = ArrayList<GridCell>()
                var step: GridCell? = goal
                while (step != null) {
                    path.add(step)
                    step = parent[step]
                }
                path.reverse()
                return PathResult(path, visited, found = true, cost = cur.g)
            }
            for (d in dirs) {
                val nx = cur.cell.x + d[0]
                val ny = cur.cell.y + d[1]
                if (nx !in 0 until width || ny !in 0 until height) continue
                if (obstacles[ny * width + nx]) continue
                val stepCost = if (d[0] != 0 && d[1] != 0) 1.4142135f else 1f
                val neighbor = GridCell(nx, ny)
                val tentativeG = cur.g + stepCost
                if (tentativeG < (gScore[neighbor] ?: Float.POSITIVE_INFINITY)) {
                    gScore[neighbor] = tentativeG
                    parent[neighbor] = cur.cell
                    pq.add(Node(neighbor, tentativeG + heuristic(neighbor, goal), tentativeG))
                }
            }
        }
        return PathResult(emptyList(), visited, found = false, cost = 0f)
    }

    /** Casts virtual 2D LiDAR rays against the occupancy grid (SIMULATION). */
    fun castVirtualLidar(
        width: Int,
        height: Int,
        obstacles: BooleanArray,
        robotX: Float,
        robotY: Float,
        headingRad: Float,
        rayCount: Int = 36,
        maxRange: Float = 8f
    ): List<LidarRay> {
        val rays = ArrayList<LidarRay>(rayCount)
        val stepSize = 0.1f
        for (i in 0 until rayCount) {
            val angle = headingRad + (i.toFloat() / rayCount) * (2f * Math.PI.toFloat())
            val dx = cos(angle)
            val dy = sin(angle)
            var dist = 0f
            while (dist < maxRange) {
                dist += stepSize
                val px = robotX + dx * dist
                val py = robotY + dy * dist
                val ix = px.toInt()
                val iy = py.toInt()
                if (ix !in 0 until width || iy !in 0 until height || obstacles[iy * width + ix]) {
                    rays.add(LidarRay(angle, dist, px, py))
                    break
                }
            }
            if (dist >= maxRange) {
                rays.add(LidarRay(angle, maxRange, robotX + dx * maxRange, robotY + dy * maxRange))
            }
        }
        return rays
    }

    /**
     * Estimates median 2D image displacement (dx, dy) between two grayscale frames using
     * Harris corners and Sum-of-Absolute-Differences (SAD) patch matching.
     */
    fun estimateTranslationVo(
        prevGray: IntArray,
        currGray: IntArray,
        width: Int,
        height: Int,
        radius: Int = 3,
        searchRadius: Int = 6
    ): Pair<Float, Float> {
        val corners = VisionEngine.detectHarrisCorners(prevGray, width, height, maxCorners = 24, threshold = 4e5f)
        if (corners.isEmpty()) return 0f to 0f
        val dxs = ArrayList<Int>(corners.size)
        val dys = ArrayList<Int>(corners.size)

        for ((cx, cy) in corners) {
            if (cx - radius - searchRadius < 0 || cx + radius + searchRadius >= width ||
                cy - radius - searchRadius < 0 || cy + radius + searchRadius >= height
            ) continue
            var bestSad = Int.MAX_VALUE
            var bestDx = 0; var bestDy = 0
            for (sy in -searchRadius..searchRadius) {
                for (sx in -searchRadius..searchRadius) {
                    var sad = 0
                    for (py in -radius..radius) {
                        val rowPrev = (cy + py) * width
                        val rowCurr = (cy + py + sy) * width
                        for (px in -radius..radius) {
                            sad += abs(prevGray[rowPrev + cx + px] - currGray[rowCurr + cx + px + sx])
                        }
                    }
                    if (sad < bestSad) { bestSad = sad; bestDx = sx; bestDy = sy }
                }
            }
            dxs.add(bestDx)
            dys.add(bestDy)
        }
        if (dxs.isEmpty()) return 0f to 0f
        dxs.sort(); dys.sort()
        return dxs[dxs.size / 2].toFloat() to dys[dys.size / 2].toFloat()
    }
}
