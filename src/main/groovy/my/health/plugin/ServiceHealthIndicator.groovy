package my.health.plugin

import org.slf4j.LoggerFactory
import org.springframework.boot.health.contributor.Health
import org.springframework.boot.health.contributor.HealthIndicator

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

class ServiceHealthIndicator implements HealthIndicator {
    private final String name
    private final String url
    private final HttpClient client
    private final HttpRequest req

    ServiceHealthIndicator(String name, String url, HttpClient client, Duration timeout) {
        this.name = name
        this.url = url.trim().replaceAll('/+$', '') + '/actuator/health'
        this.client = client
        this.req = HttpRequest.newBuilder(URI.create(this.url))
                .timeout(timeout)
                .GET()
                .build()
    }

    @Override
    Health health() {
        long started = System.nanoTime()
        try {
            //Log to check if the endpoint was getting called
            //LoggerFactory.getLogger('LOGGER.TEST.ERLIS').warn('SENT REQUEST FROM HOST TO TASKTRACKER')
            int status = client.send(req, HttpResponse.BodyHandlers.discarding()).statusCode()
            Health.Builder builder = (status >= 200 && status < 300) ? Health.up() : Health.down()

            long durationMs = Math.round((System.nanoTime() - started) / 1_000_000.0)
            return builder
                    .withDetail('service', name)
                    // .withDetail('url', url)
                    .withDetail('statusCode', status)
                    .withDetail('responseTimeMs', durationMs)
                    .build()
        } catch (Exception ex) {
            long durationMs = Math.round((System.nanoTime() - started) / 1_000_000.0)
            return Health.down()
                    .withDetail('service', name)
                    // .withDetail('url', url)
                    .withDetail('error', ex.getClass().getSimpleName())
                    .withDetail('responseTimeMs', durationMs)
                    .build()
        }
    }
}
