import 'dart:convert';

import 'package:http/http.dart' as http;

import '../config/app_config.dart';

class SystemService {
  Future<Map<String, dynamic>> getStatus() async {
    final uri = Uri.parse('${AppConfig.apiBaseUrl}/api/v1/system/status');

    final response = await http
        .get(uri, headers: {'Accept': 'application/json'})
        .timeout(AppConfig.requestTimeout);

    if (response.statusCode != 200) {
      throw Exception('Backend no disponible: HTTP ${response.statusCode}');
    }

    final data = jsonDecode(response.body);

    if (data is! Map<String, dynamic>) {
      throw const FormatException('Respuesta inválida del backend.');
    }

    if (data['status'] != 'UP' ||
        data['application'] != 'UPSGlam' ||
        data['reactive'] != true) {
      throw const FormatException(
        'El servicio no corresponde al backend esperado.',
      );
    }

    return data;
  }
}
