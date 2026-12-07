import 'dart:convert';
import 'dart:typed_data';

import 'package:http/http.dart' as http;
import 'package:crypto/crypto.dart';

import '../config/app_config.dart';
import '../models/job_history.dart';

class HistoryService {
  Future<http.Response> _get(
    String path,
    String token, {
    String accept = 'application/json',
  }) async {
    final client = http.Client();
    try {
      final request = http.Request(
        'GET',
        Uri.parse('${AppConfig.apiBaseUrl}$path'),
      );
      request.followRedirects = false;
      request.headers.addAll({
        'Authorization': 'Bearer $token',
        'Accept': accept,
      });
      final response = await client
          .send(request)
          .then(http.Response.fromStream)
          .timeout(AppConfig.requestTimeout);
      if (response.statusCode != 200) {
        throw StateError('Consulta rechazada: HTTP ${response.statusCode}');
      }
      return response;
    } finally {
      client.close();
    }
  }

  Future<List<JobHistory>> list(
    String token,
    String userId, {
    int offset = 0,
  }) async {
    final response = await _get(
      '/api/v1/history?limit=20&offset=$offset',
      token,
    );
    final rows = (jsonDecode(response.body) as List)
        .map((e) => JobHistory(e as Map<String, dynamic>))
        .toList();
    if (rows.length > 20 || rows.any((e) => e.userId != userId)) {
      throw const FormatException('Historial inválido.');
    }
    return rows;
  }

  Future<JobHistory> detail(String token, JobHistory job) async {
    final response = await _get('/api/v1/jobs/${job.id}', token);
    final result = JobHistory(
      jsonDecode(response.body) as Map<String, dynamic>,
    );
    if (result.id != job.id || result.userId != job.userId) {
      throw const FormatException('Identidad del resultado inválida.');
    }
    return result;
  }

  Future<Uint8List> download(String token, JobHistory job) async {
    if (!job.successful) {
      throw StateError('Resultado no disponible.');
    }
    final response = await _get(
      '/api/v1/jobs/${job.id}/result',
      token,
      accept: 'image/png',
    );
    final bytes = response.bodyBytes;
    if (!(response.headers['content-type'] ?? '').startsWith('image/png') ||
        bytes.length != job.data['output_bytes'] ||
        bytes.length > 50 * 1024 * 1024 ||
        sha256.convert(bytes).toString() != job.data['output_sha256']) {
      throw const FormatException('Integridad del PNG no verificada.');
    }
    return bytes;
  }
}
