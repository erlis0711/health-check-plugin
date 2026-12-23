package my.health.plugin

import grails.plugins.*
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.BeanRegistrar
import org.springframework.beans.factory.BeanRegistry
import org.springframework.core.env.Environment

import java.util.logging.Logger

class MyHealthPluginGrailsPlugin extends Plugin {

    // the version or versions of Grails the plugin is designed for
    def grailsVersion = "8.0.0  > *"
    // resources that are excluded from plugin packaging
    def pluginExcludes = [
            "grails-app/views/error.gsp"
    ]

    def title = "My health plugin" // Headline display name of the plugin
    def author = "Erlis Gjergji"
    def authorEmail = "erlisgjergji0711@gmail.com"
    def description = '''\
   A health check plugin built to monitor the base service's health in a web or non-web application.
   '''
    def profiles = ['web']

    // URL to the plugin's documentation
    //    def documentation = "https://github.com/erlis0711/health-check-plugin"

    @Override
    BeanRegistrar beanRegistrar() {
        { BeanRegistry registry, Environment env ->
            /* Log to see if plugin is running
            LoggerFactory.getLogger('my.health.plugin')
                    .info('my-health-plugin: registrar ran')
             */

            if (!env.getProperty('health-check.enabled', Boolean, true)) {
                return
            }
            registry.registerBean('myHealthPluginProperties', MyHealthPluginProperties)
            registry.registerBean('myHealthPluginServiceRegistrar', ServiceHealthRegistrar)
        } as BeanRegistrar
    }
}