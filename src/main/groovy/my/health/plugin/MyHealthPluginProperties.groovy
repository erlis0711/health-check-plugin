package my.health.plugin

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.InitializingBean
import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = 'health-check')
class MyHealthPluginProperties implements InitializingBean {
    boolean enabled = true
    int timeoutMs = 2000
    int cacheTtlMs = 10000
    boolean acceptAny2xx = false
    List<ServiceEntry> services = []

    static class ServiceEntry {
        String name
        String url
    }

    @Override
    void afterPropertiesSet() {
        def log = LoggerFactory.getLogger('my.health.plugin')
        log.info('my-health-plugin: timeout={} ms, cache ttl={} ms, {} service(s)',
                timeoutMs, cacheTtlMs, services.size())
        services.each { log.info('my-health-plugin:   {} -> {}', it.name, it.url) }
    }

}
