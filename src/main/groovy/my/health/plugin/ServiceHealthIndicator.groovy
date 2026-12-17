package my.health.plugin

import org.springframework.boot.health.contributor.Health
import org.springframework.boot.health.contributor.HealthIndicator

class ServiceHealthIndicator implements HealthIndicator {
    private final String name
    private final String url

    ServiceHealthIndicator(String name, String url) {
        this.name = name
        this.url = url
    }

    @Override
    Health health() {
        Health.up().withDetail('stub', true).build()
    }
}
