package my.health.plugin

import org.springframework.boot.health.contributor.Health
import org.springframework.boot.health.contributor.Status
import spock.lang.Specification
import spock.lang.Unroll

import java.net.ConnectException
import java.net.http.HttpClient
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration

class ServiceHealthIndicatorSpec extends Specification {

    static final String NAME = 'tasktracker'
    static final String URL = 'http://localhost:8081/actuator/health'

    private ServiceHealthIndicator newIndicator(HttpClient client) {
        return new ServiceHealthIndicator(NAME, URL, client, Duration.ofMillis(2000))
    }

    private HttpResponse fakeResponse(int code) {
        return Mock(HttpResponse) { statusCode() >> code }
    }

    // ---------- answers from the service ----------

    def "reports UP when the service answers 200"() {
        given:
        def client = Mock(HttpClient)
        def indicator = newIndicator(client)

        when:
        Health health = indicator.health()

        then:
        1 * client.send(_, _) >> fakeResponse(200)
        health.status == Status.UP
        health.details.service == NAME
        !health.details.containsKey('error')
        // If you added the status code detail, also check it:
        // health.details.statusCode == 200
    }

    def "reports DOWN when the service answers 503"() {
        given:
        def client = Mock(HttpClient)
        def indicator = newIndicator(client)

        when:
        Health health = indicator.health()

        then:
        1 * client.send(_, _) >> fakeResponse(503)
        health.status == Status.DOWN
        health.details.service == NAME
        // health.details.statusCode == 503
    }

    @Unroll
    def "status code #code gives #expected"() {
        given:
        def client = Mock(HttpClient)
        client.send(_, _) >> fakeResponse(code)

        expect:
        newIndicator(client).health().status == expected

        where:
        code || expected
        200  || Status.UP
        204  || Status.UP
        299  || Status.UP
        301  || Status.DOWN
        302  || Status.DOWN
        404  || Status.DOWN
        500  || Status.DOWN
        503  || Status.DOWN
    }

    // ---------- no answer at all ----------

    def "reports DOWN and hides the message when the connection is refused"() {
        given:
        def client = Mock(HttpClient)
        client.send(_, _) >> { throw new ConnectException('secret-host:8443 refused') }

        when:
        Health health = newIndicator(client).health()

        then:
        health.status == Status.DOWN
        health.details.error == 'ConnectException'            // type only
        !health.details.toString().contains('secret-host')    // no leak
    }

    def "reports DOWN when the request times out"() {
        given:
        def client = Mock(HttpClient)
        client.send(_, _) >> { throw new HttpTimeoutException('request timed out') }

        when:
        Health health = newIndicator(client).health()

        then:
        health.status == Status.DOWN
        health.details.error == 'HttpTimeoutException'
        health.details.service == NAME
    }

    def "reports DOWN for an unexpected runtime error instead of throwing"() {
        given:
        def client = Mock(HttpClient)
        client.send(_, _) >> { throw new IllegalStateException('boom with secret-token') }

        when:
        Health health = newIndicator(client).health()

        then:
        noExceptionThrown()
        health.status == Status.DOWN
        !health.details.toString().contains('secret-token')
    }
}