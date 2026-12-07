import 'dart:convert';
import 'dart:typed_data';

import 'package:http/http.dart' as http;
import 'package:crypto/crypto.dart';
import 'package:http_parser/http_parser.dart';

import '../config/app_config.dart';

class ProcessingResult {
  final Map<String, dynamic> job;
  final Uint8List bytes;
  ProcessingResult(this.job, this.bytes);
}

class ProcessingService {
  Future<ProcessingResult> process({
    required String token,
    required String userId,
    required Uint8List bytes,
    required String filter,
    double opacity = .85,
    double logoWidth = .25,
  }) async {
    final client = http.Client();
    try {
      final png =
          bytes.length >= 8 &&
          bytes[0] == 137 &&
          bytes[1] == 80 &&
          bytes[2] == 78 &&
          bytes[3] == 71;
      final jpeg =
          bytes.length >= 3 &&
          bytes[0] == 255 &&
          bytes[1] == 216 &&
          bytes[2] == 255;
      if (!png && !jpeg) {
        throw const FormatException('Selecciona una imagen JPEG o PNG.');
      }
      if (bytes.length > AppConfig.maxImageBytes) {
        throw const FormatException('La imagen supera 20 MiB.');
      }
      final request = http.MultipartRequest(
        'POST',
        Uri.parse('${AppConfig.apiBaseUrl}/api/v1/process'),
      );
      request.followRedirects = false;
      request.headers.addAll({
        'Authorization': 'Bearer $token',
        'Accept': 'application/json',
      });
      request.fields['filter'] = filter;
      if (filter == 'ups') {
        request.fields['opacity'] = opacity.toString();
        request.fields['logo_width'] = logoWidth.toString();
      }
      // MultipartFile defaults to octet-stream; use a parsed multipart MIME type.
      request.files.add(
        http.MultipartFile.fromBytes(
          'image',
          bytes,
          filename: png ? 'image.png' : 'image.jpg',
          contentType: MediaType('image', png ? 'png' : 'jpeg'),
        ),
      );
      final response = await client
          .send(request)
          .then(http.Response.fromStream)
          .timeout(AppConfig.processingTimeout);
      if (response.statusCode != 200) {
        throw StateError(
          'Procesamiento rechazado: HTTP ${response.statusCode}. Consulta el historial antes de reintentar.',
        );
      }
      final job = jsonDecode(response.body) as Map<String, dynamic>;
      final id = job['job_id'];
      if (job['user_id'] != userId ||
          job['status'] != 'SUCCESS' ||
          job['filter'] != filter ||
          id is! String ||
          !RegExp(r'^[0-9a-fA-F-]{36}$').hasMatch(id) ||
          job['metrics'] is! Map<String, dynamic>) {
        throw const FormatException('Respuesta de procesamiento inválida.');
      }
      final download = http.Request(
        'GET',
        Uri.parse('${AppConfig.apiBaseUrl}/api/v1/jobs/$id/result'),
      );
      download.followRedirects = false;
      download.headers.addAll({
        'Authorization': 'Bearer $token',
        'Accept': 'image/png',
      });
      final result = await client
          .send(download)
          .then(http.Response.fromStream)
          .timeout(AppConfig.requestTimeout);
      if (result.statusCode != 200 ||
          !(result.headers['content-type'] ?? '').startsWith('image/png') ||
          result.bodyBytes.length != job['output_bytes'] ||
          sha256.convert(result.bodyBytes).toString() != job['output_sha256']) {
        throw const FormatException(
          'No se pudo verificar el resultado guardado.',
        );
      }
      return ProcessingResult(job, result.bodyBytes);
    } finally {
      client.close();
    }
  }
}
