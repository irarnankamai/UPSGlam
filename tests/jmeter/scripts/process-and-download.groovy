
import groovy.json.JsonSlurper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

// UPSGlam - Flujo completo de procesamiento CUDA

def property = { String key ->
    String value = props.getProperty(key)

    if (value == null || value.trim().isEmpty()) {
        throw new IllegalStateException(
            "MISSING_PROPERTY_" + key
        )
    }

    return value
}

def verify = { boolean condition, String code ->
    if (!condition) {
        throw new IllegalStateException(code)
    }
}

def sha256 = { byte[] bytes ->
    MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .encodeHex()
        .toString()
}

def elapsedMs = { long start ->
    (System.nanoTime() - start) / 1000000.0d
}

// Evitar reutilizar metricas de iteraciones anteriores
[
    "job_id",
    "filter",
    "kernel_ms",
    "processing_ms",
    "output_sha256",
    "process_http_ms",
    "download_http_ms",
    "user_id",
    "process_status",
    "download_status",
    "error_code"
].each {
    vars.put(it, "")
}

vars.put("integrity_ok", "false")
vars.put("outcome", "UNEXPECTED_ERROR")
vars.put("scenario", property("test.scenario"))

String phase = "INITIALIZATION"

try {
    String token = vars.get("access_token")
    String userId = vars.get("authenticated_user_id")

    verify(token != null && !token.isEmpty(),
        "MISSING_TOKEN")

    verify(userId != null && !userId.isEmpty(),
        "MISSING_USER")

    vars.put("user_id", userId)

    HttpClient client =
        (HttpClient) vars.getObject("http_client")

    verify(client != null, "MISSING_HTTP_CLIENT")

    String backend = property("api.protocol") +
        "://" + property("api.host") +
        ":" + property("api.port")

    String filter = property("test.filter")

    verify(filter == "gaussian",
        "UNSUPPORTED_EXPERIMENT_FILTER")

    vars.put("filter", filter)

    // Cargar y verificar la imagen una vez por hilo
    byte[] image = (byte[]) vars.getObject("input_image")

    if (image == null) {

        image = Files.readAllBytes(
            Paths.get(property("image.path"))
        )

        verify(
            image.length ==
                property("image.input.bytes").toLong(),
            "INPUT_SIZE_MISMATCH"
        )

        verify(
            sha256(image) ==
                property("image.input.sha256"),
            "INPUT_SHA256_MISMATCH"
        )

        vars.putObject("input_image", image)
    }

    // Construccion multipart/form-data
    String boundary = "UPSGlam-" +
        UUID.randomUUID().toString()

    def multipart = new ByteArrayOutputStream()

    def writeText = { String value ->
        multipart.write(
            value.getBytes(StandardCharsets.UTF_8)
        )
    }

    writeText("--" + boundary + "\r\n")

    writeText(
        'Content-Disposition: form-data; name="filter"' +
        "\r\n\r\n"
    )

    writeText(filter + "\r\n")

    writeText("--" + boundary + "\r\n")

    writeText(
        'Content-Disposition: form-data; name="image"; ' +
        'filename="original.jpg"' + "\r\n"
    )

    writeText(
        "Content-Type: " +
        property("image.content.type") +
        "\r\n\r\n"
    )

    multipart.write(image)

    writeText("\r\n--" + boundary + "--\r\n")

    byte[] requestBytes = multipart.toByteArray()

    // 1. Solicitud real de procesamiento
    phase = "PROCESS"

    def processRequest = HttpRequest.newBuilder(
        URI.create(backend + "/api/v1/process")
    )
        .timeout(Duration.ofMillis(
            property("http.response.timeout").toLong()
        ))
        .header("Authorization", "Bearer " + token)
        .header(
            "Content-Type",
            "multipart/form-data; boundary=" + boundary
        )
        .header("Accept", "application/json")
        .POST(
            HttpRequest.BodyPublishers
                .ofByteArray(requestBytes)
        )
        .build()

    long processStart = System.nanoTime()

    def processResponse = client.send(
        processRequest,
        HttpResponse.BodyHandlers.ofString()
    )

    vars.put(
        "process_http_ms",
        elapsedMs(processStart).toString()
    )

    int status = processResponse.statusCode()

    vars.put("process_status", status.toString())

    SampleResult.setResponseCode(status.toString())

    def json = new JsonSlurper()
        .parseText(processResponse.body())

    // Registrar identificador incluso ante un error
    if (json.job_id != null) {
        vars.put("job_id", json.job_id.toString())
    }

    // Rechazo controlado por saturacion
    if (status == 429) {

        String errorCode = json.code?.toString() ?: ""

        verify(
            errorCode in ["SERVICE_BUSY", "GPU_BUSY"],
            "UNEXPECTED_429"
        )

        vars.put("error_code", errorCode)
        vars.put("outcome", "CONTROLLED_REJECTION")

        SampleResult.setSuccessful(false)
        SampleResult.setResponseCode("429")
        SampleResult.setResponseMessage(
            "CONTROLLED_REJECTION"
        )

        SampleResult.setResponseData(
            "Controlled admission rejection",
            "UTF-8"
        )

        return
    }

    verify(status == 200, "PROCESS_HTTP_" + status)

    // 2. Validar identidad y respuesta
    phase = "VALIDATE_PROCESS"

    String jobId = json.job_id?.toString()

    verify(jobId != null && !jobId.isEmpty(),
        "MISSING_JOB_ID")

    UUID.fromString(jobId)

    vars.put("job_id", jobId)

    verify(json.user_id?.toString() == userId,
        "USER_ID_MISMATCH")

    verify(json.status == "SUCCESS",
        "INVALID_JOB_STATUS")

    verify(json.filter == filter,
        "FILTER_MISMATCH")

    verify(json.gpu_name == property("cuda.gpu"),
        "GPU_MISMATCH")

    verify(
        json.output_bytes instanceof Number &&
        json.output_bytes.longValue() ==
            property("output.bytes").toLong(),
        "OUTPUT_SIZE_MISMATCH"
    )

    verify(
        json.output_sha256 ==
            property("output.sha256"),
        "OUTPUT_SHA256_MISMATCH"
    )

    vars.put(
        "output_sha256",
        json.output_sha256.toString()
    )

    // 3. Validar metricas reales de CUDA
    phase = "VALIDATE_CUDA"

    def metrics = json.metrics

    verify(metrics != null, "MISSING_CUDA_METRICS")

    verify(metrics.status == "SUCCESS",
        "INVALID_METRICS_STATUS")

    verify(metrics.filter == filter,
        "METRICS_FILTER_MISMATCH")

    verify(
        metrics.width == property("image.width").toInteger(),
        "WIDTH_MISMATCH"
    )

    verify(
        metrics.height == property("image.height").toInteger(),
        "HEIGHT_MISMATCH"
    )

    def expectedBlock = [
        property("cuda.block.x").toInteger(),
        property("cuda.block.y").toInteger(),
        property("cuda.block.z").toInteger()
    ]

    def expectedGrid = [
        property("cuda.grid.x").toInteger(),
        property("cuda.grid.y").toInteger(),
        property("cuda.grid.z").toInteger()
    ]

    verify(metrics.block == expectedBlock,
        "BLOCK_MISMATCH")

    verify(metrics.grid == expectedGrid,
        "GRID_MISMATCH")

    long calculatedThreads =
        expectedBlock.inject(1L) { a, b -> a * b } *
        expectedGrid.inject(1L) { a, b -> a * b }

    verify(
        metrics.total_threads == calculatedThreads &&
        calculatedThreads ==
            property("cuda.total.threads").toLong(),
        "THREAD_COUNT_MISMATCH"
    )

    verify(
        metrics.kernel_ms instanceof Number &&
        Double.isFinite(metrics.kernel_ms.doubleValue()) &&
        metrics.kernel_ms.doubleValue() > 0,
        "INVALID_KERNEL_TIME"
    )

    verify(
        metrics.processing_ms instanceof Number &&
        Double.isFinite(
            metrics.processing_ms.doubleValue()
        ) &&
        metrics.processing_ms.doubleValue() >=
            metrics.kernel_ms.doubleValue(),
        "INVALID_PROCESSING_TIME"
    )

    vars.put("kernel_ms", metrics.kernel_ms.toString())

    vars.put(
        "processing_ms",
        metrics.processing_ms.toString()
    )

    // 4. Descargar el resultado PNG real
    phase = "DOWNLOAD"

    String resultPath =
        "/api/v1/jobs/" + jobId + "/result"

    verify(json.result_url == resultPath,
        "RESULT_URL_MISMATCH")

    def downloadRequest = HttpRequest.newBuilder(
        URI.create(backend + resultPath)
    )
        .timeout(Duration.ofMillis(
            property("http.response.timeout").toLong()
        ))
        .header("Authorization", "Bearer " + token)
        .header("Accept", "image/png")
        .GET()
        .build()

    long downloadStart = System.nanoTime()

    def downloadResponse = client.send(
        downloadRequest,
        HttpResponse.BodyHandlers.ofByteArray()
    )

    vars.put(
        "download_http_ms",
        elapsedMs(downloadStart).toString()
    )

    vars.put(
        "download_status",
        downloadResponse.statusCode().toString()
    )

    verify(
        downloadResponse.statusCode() == 200,
        "DOWNLOAD_HTTP_" + downloadResponse.statusCode()
    )

    // 5. Validar integridad del archivo descargado
    phase = "VALIDATE_DOWNLOAD"

    String contentType = downloadResponse.headers()
        .firstValue("Content-Type")
        .orElse("")

    verify(
        contentType.split(";")[0].trim()
            .equalsIgnoreCase(
                property("output.content.type")
            ),
        "INVALID_DOWNLOAD_CONTENT_TYPE"
    )

    String cacheControl = downloadResponse.headers()
        .firstValue("Cache-Control")
        .orElse("")

    verify(
        cacheControl.toLowerCase().contains("no-store"),
        "MISSING_CACHE_PROTECTION"
    )

    byte[] result = downloadResponse.body()

    verify(
        result.length == property("output.bytes").toLong(),
        "DOWNLOAD_SIZE_MISMATCH"
    )

    verify(
        result.length >= 8 &&
        result[0..7].collect { it & 0xff } ==
            [137, 80, 78, 71, 13, 10, 26, 10],
        "INVALID_PNG_SIGNATURE"
    )

    String downloadedHash = sha256(result)

    verify(
        downloadedHash == property("output.sha256") &&
        downloadedHash == json.output_sha256,
        "DOWNLOAD_SHA256_MISMATCH"
    )

    vars.put("integrity_ok", "true")
    vars.put("outcome", "SUCCESS")

    SampleResult.setSuccessful(true)
    SampleResult.setResponseCode("200")
    SampleResult.setResponseMessage(
        "PROCESS_AND_DOWNLOAD_SUCCESS"
    )

    SampleResult.setResponseData(
        "CUDA metrics and PNG integrity verified",
        "UTF-8"
    )

} catch (Exception ex) {

    vars.put("outcome", "UNEXPECTED_ERROR")
    vars.put("integrity_ok", "false")

    String safeCode = phase + "_ERROR"

    if (ex instanceof IllegalStateException &&
        ex.message != null &&
        ex.message ==~ /[A-Z0-9_]+/) {

        safeCode = ex.message
    }

    vars.put("error_code", safeCode)

    SampleResult.setSuccessful(false)
    SampleResult.setResponseCode("VALIDATION_ERROR")
    SampleResult.setResponseMessage(safeCode)

    SampleResult.setResponseData(
        "Unexpected error in phase " + phase,
        "UTF-8"
    )

    // Detener la prueba ante errores inesperados
    SampleResult.setStopTest(true)
}
