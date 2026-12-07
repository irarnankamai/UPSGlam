
import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

// UPSGlam - Autenticacion real de usuarios virtuales

def required = { String key ->
    String value = props.getProperty(key)

    if (value == null || value.trim().isEmpty()) {
        throw new IllegalStateException(
            "MISSING_PROPERTY_" + key
        )
    }

    return value
}

vars.put("scenario",
    props.getProperty("test.scenario", "pilot"))

vars.put("outcome", "AUTH_ERROR")

String alias = ctx.getThreadNum() % 2 == 0 ? "A" : "B"
String prefix = "user." + alias.toLowerCase()

vars.put("user_alias", alias)

try {
    String email = required(prefix + ".email")
    String password = required(prefix + ".password")
    String apiKey = required("supabase.publishable.key")

    String url = required("supabase.url") +
        "/auth/v1/token?grant_type=password"

    def client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofMillis(
            required("http.connect.timeout").toLong()
        ))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    String body = JsonOutput.toJson([
        email: email,
        password: password
    ])

    def request = HttpRequest.newBuilder(URI.create(url))
        .timeout(Duration.ofMillis(
            required("http.response.timeout").toLong()
        ))
        .header("apikey", apiKey)
        .header("Content-Type", "application/json")
        .header("Accept", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body))
        .build()

    def response = client.send(
        request,
        HttpResponse.BodyHandlers.ofString()
    )

    SampleResult.setResponseCode(
        response.statusCode().toString()
    )

    if (response.statusCode() != 200) {
        throw new IllegalStateException(
            "AUTH_HTTP_" + response.statusCode()
        )
    }

    def json = new JsonSlurper()
        .parseText(response.body())

    String token = json.access_token?.toString()
    String userId = json.user?.id?.toString()

    if (!token || !userId) {
        throw new IllegalStateException(
            "INVALID_AUTH_RESPONSE"
        )
    }

    UUID.fromString(userId)

    // Confirmar identidad con el backend Java
    String backend = required("api.protocol") +
        "://" + required("api.host") +
        ":" + required("api.port")

    def identityRequest = HttpRequest.newBuilder(
        URI.create(backend + "/api/v1/auth/me")
    )
        .timeout(Duration.ofMillis(
            required("http.response.timeout").toLong()
        ))
        .header("Authorization", "Bearer " + token)
        .header("Accept", "application/json")
        .GET()
        .build()

    def identityResponse = client.send(
        identityRequest,
        HttpResponse.BodyHandlers.ofString()
    )

    if (identityResponse.statusCode() != 200) {
        throw new IllegalStateException(
            "BACKEND_IDENTITY_ERROR"
        )
    }

    def identity = new JsonSlurper()
        .parseText(identityResponse.body())

    if (identity.user_id?.toString() != userId) {
        throw new IllegalStateException(
            "USER_IDENTITY_MISMATCH"
        )
    }

    // Variables privadas de cada hilo virtual
    vars.put("access_token", token)
    vars.put("authenticated_user_id", userId)

    // Reutilizar cliente HTTP por usuario virtual
    vars.putObject("http_client", client)

    vars.put("outcome", "AUTH_SUCCESS")

    SampleResult.setSuccessful(true)
    SampleResult.setResponseCode("200")
    SampleResult.setResponseMessage("AUTH_SUCCESS")
    SampleResult.setResponseData(
        "Authentication and identity verified",
        "UTF-8"
    )

} catch (Exception ex) {

    vars.remove("access_token")
    vars.remove("authenticated_user_id")

    vars.put("outcome", "AUTH_ERROR")

    SampleResult.setSuccessful(false)
    SampleResult.setResponseCode("AUTH_ERROR")
    SampleResult.setResponseMessage("Authentication failed")
    SampleResult.setResponseData(
        "Authentication failed; thread stopped",
        "UTF-8"
    )

    SampleResult.setStopThread(true)
}
