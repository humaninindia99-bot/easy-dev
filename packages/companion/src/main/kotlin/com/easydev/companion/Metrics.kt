package com.easydev.companion

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Latency histogram with fixed buckets; thread-safe, allocation-light. */
class LatencyHistogram {
    companion object {
        val BUCKET_BOUNDS_MS = longArrayOf(10, 50, 100, 250, 500, 1_000, 2_500, 5_000, 10_000, 30_000)
    }

    private val buckets = Array(BUCKET_BOUNDS_MS.size + 1) { AtomicLong() }
    private val count = AtomicLong()
    private val sumMs = AtomicLong()
    private val maxMs = AtomicLong()

    fun record(ms: Long) {
        val v = ms.coerceAtLeast(0)
        count.incrementAndGet()
        sumMs.addAndGet(v)
        maxMs.accumulateAndGet(v) { a, b -> maxOf(a, b) }
        val idx = BUCKET_BOUNDS_MS.indexOfFirst { v <= it }.let { if (it < 0) BUCKET_BOUNDS_MS.size else it }
        buckets[idx].incrementAndGet()
    }

    fun snapshot(): LatencySnapshot {
        val c = count.get()
        var cumulative = 0L
        val map = LinkedHashMap<String, Long>()
        for (i in BUCKET_BOUNDS_MS.indices) {
            cumulative += buckets[i].get()
            map[BUCKET_BOUNDS_MS[i].toString()] = cumulative
        }
        cumulative += buckets[BUCKET_BOUNDS_MS.size].get()
        map["+Inf"] = cumulative
        return LatencySnapshot(
            count = c,
            avgMs = if (c == 0L) 0.0 else sumMs.get().toDouble() / c,
            maxMs = maxMs.get(),
            buckets = map,
        )
    }
}

/**
 * In-process metrics: request/error counters, per-route and per-status-class
 * counts, latency histograms, proxy and auth counters. Exposed via /metrics
 * (JSON or Prometheus text). Resets on restart, like any process metrics.
 */
class Metrics(private val startedAtMs: Long = System.currentTimeMillis()) {
    val requestsTotal = AtomicLong()
    val errorsTotal = AtomicLong()          // 5xx
    val clientErrorsTotal = AtomicLong()    // 4xx
    val rateLimitedTotal = AtomicLong()
    val authFailuresTotal = AtomicLong()
    val refreshReuseDetectedTotal = AtomicLong()
    val proxyRequestsTotal = AtomicLong()
    val proxyErrorsTotal = AtomicLong()
    val proxyRetriesTotal = AtomicLong()

    private val byRoute = ConcurrentHashMap<String, AtomicLong>()
    private val byStatusClass = ConcurrentHashMap<String, AtomicLong>()
    val latency = LatencyHistogram()
    val proxyLatency = LatencyHistogram()

    fun uptimeSeconds(): Long = (System.currentTimeMillis() - startedAtMs) / 1000

    /** Coarse route group, so label cardinality stays bounded. */
    fun routeGroup(path: String): String = when {
        path.startsWith("/proxy/") -> "proxy"
        path.startsWith("/auth/") -> "auth"
        path == "/health" || path == "/global/health" || path == "/health/ready" -> "health"
        path == "/metrics" -> "metrics"
        path == "/me" || path.startsWith("/me/") -> "me"
        path == "/servers" || path.startsWith("/servers/") -> "servers"
        path == "/" || path == "/app" || path == "/api/docs" || path == "/download/apk" -> "web"
        else -> "other"
    }

    fun recordRequest(path: String, status: Int, durationMs: Long) {
        requestsTotal.incrementAndGet()
        byRoute.computeIfAbsent(routeGroup(path)) { AtomicLong() }.incrementAndGet()
        byStatusClass.computeIfAbsent("${status / 100}xx") { AtomicLong() }.incrementAndGet()
        if (status >= 500) errorsTotal.incrementAndGet()
        else if (status >= 400) clientErrorsTotal.incrementAndGet()
        if (status == 429) rateLimitedTotal.incrementAndGet()
        latency.record(durationMs)
        if (path.startsWith("/proxy/")) {
            proxyRequestsTotal.incrementAndGet()
            proxyLatency.record(durationMs)
            if (status >= 500) proxyErrorsTotal.incrementAndGet()
        }
    }

    fun snapshot(dbPool: DbPoolSnapshot?): MetricsSnapshot = MetricsSnapshot(
        version = VERSION,
        uptimeSeconds = uptimeSeconds(),
        requestsTotal = requestsTotal.get(),
        errorsTotal = errorsTotal.get(),
        clientErrorsTotal = clientErrorsTotal.get(),
        rateLimitedTotal = rateLimitedTotal.get(),
        authFailuresTotal = authFailuresTotal.get(),
        refreshReuseDetectedTotal = refreshReuseDetectedTotal.get(),
        proxyRequestsTotal = proxyRequestsTotal.get(),
        proxyErrorsTotal = proxyErrorsTotal.get(),
        proxyRetriesTotal = proxyRetriesTotal.get(),
        requestsByRoute = byRoute.mapValues { it.value.get() }.toSortedMap(),
        requestsByStatusClass = byStatusClass.mapValues { it.value.get() }.toSortedMap(),
        latency = latency.snapshot(),
        proxyLatency = proxyLatency.snapshot(),
        dbPool = dbPool,
    )

    /** Prometheus text exposition format. */
    fun prometheus(dbPool: DbPoolSnapshot?): String {
        val s = snapshot(dbPool)
        val sb = StringBuilder()
        fun counter(name: String, help: String, value: Long) {
            sb.append("# HELP ").append(name).append(' ').append(help).append('\n')
            sb.append("# TYPE ").append(name).append(" counter\n")
            sb.append(name).append(' ').append(value).append('\n')
        }
        fun gauge(name: String, help: String, value: Number) {
            sb.append("# HELP ").append(name).append(' ').append(help).append('\n')
            sb.append("# TYPE ").append(name).append(" gauge\n")
            sb.append(name).append(' ').append(value).append('\n')
        }
        counter("easydev_companion_requests_total", "Total HTTP requests", s.requestsTotal)
        counter("easydev_companion_errors_total", "Total 5xx responses", s.errorsTotal)
        counter("easydev_companion_client_errors_total", "Total 4xx responses", s.clientErrorsTotal)
        counter("easydev_companion_rate_limited_total", "Total 429 responses", s.rateLimitedTotal)
        counter("easydev_companion_auth_failures_total", "Failed logins / refreshes", s.authFailuresTotal)
        counter("easydev_companion_refresh_reuse_detected_total", "Refresh token reuse detections", s.refreshReuseDetectedTotal)
        counter("easydev_companion_proxy_requests_total", "Proxied requests", s.proxyRequestsTotal)
        counter("easydev_companion_proxy_errors_total", "Proxied requests ending in 5xx", s.proxyErrorsTotal)
        counter("easydev_companion_proxy_retries_total", "Upstream retry attempts", s.proxyRetriesTotal)
        gauge("easydev_companion_uptime_seconds", "Process uptime", s.uptimeSeconds)
        sb.append("# HELP easydev_companion_requests_by_route Requests by route group\n")
        sb.append("# TYPE easydev_companion_requests_by_route counter\n")
        for ((route, v) in s.requestsByRoute)
            sb.append("easydev_companion_requests_by_route{route=\"").append(route).append("\"} ").append(v).append('\n')
        sb.append("# HELP easydev_companion_request_latency_ms Request latency histogram\n")
        sb.append("# TYPE easydev_companion_request_latency_ms histogram\n")
        for ((bound, v) in s.latency.buckets)
            sb.append("easydev_companion_request_latency_ms_bucket{le=\"").append(bound).append("\"} ").append(v).append('\n')
        sb.append("easydev_companion_request_latency_ms_count ").append(s.latency.count).append('\n')
        if (dbPool != null) {
            gauge("easydev_companion_db_pool_active", "Active DB connections", dbPool.activeConnections)
            gauge("easydev_companion_db_pool_idle", "Idle DB connections", dbPool.idleConnections)
            gauge("easydev_companion_db_pool_total", "Total DB connections", dbPool.totalConnections)
            gauge("easydev_companion_db_pool_awaiting", "Threads awaiting a DB connection", dbPool.threadsAwaitingConnection)
        }
        return sb.toString()
    }
}
