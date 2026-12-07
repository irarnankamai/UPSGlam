import 'dart:convert';

import 'package:http/http.dart' as http;

import '../config/app_config.dart';

class IdentityService {
  Future<void> verify(String token, String userId) async {
    final response = await http
        .get(
          Uri.parse('${AppConfig.apiBaseUrl}/api/v1/auth/me'),
          headers: {
            'Authorization': 'Bearer $token',
            'Accept': 'application/json',
          },
        )
        .timeout(AppConfig.requestTimeout);
    if (response.statusCode != 200) throw StateError('Identidad no verificada');
    final data = jsonDecode(response.body);
    if (data is! Map<String, dynamic> ||
        data['user_id'] != userId ||
        data['authenticated'] != true) {
      throw StateError('Identidad no coincide');
    }
  }
}
