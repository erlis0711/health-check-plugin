package my.health.plugin

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.InitializingBean
import org.springframework.boot.health.registry.HealthContributorRegistry

import java.net.http.HttpClient
import java.time.Duration

class ServiceHealthRegistrar implements InitializingBean {
    private final MyHealthPluginProperties props
    private final HealthContributorRegistry registry

    ServiceHealthRegistrar(MyHealthPluginProperties props, HealthContributorRegistry registry) {
        this.props = props
        this.registry = registry
    }

    @Override
    void afterPropertiesSet() {
        def log = LoggerFactory.getLogger('my.health.plugin')
        props.services.each {s ->
            if (!s.name?.trim() || !s.url?.trim()) {
                log.warn('my-health-plugin: skipping a service entry with a blank name or url')
                return
            }
            registry.registerContributor(s.name, new ServiceHealthIndicator(s.name, s.url, HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(props.timeoutMs)).build(), Duration.ofMillis(props.timeoutMs)))
            log.info('my-health-plugin: registered health component {}', s.name)
        }
    }
}
