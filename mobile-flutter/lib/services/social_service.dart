import 'dart:typed_data';

import 'package:http/http.dart' as http;
import 'package:supabase_flutter/supabase_flutter.dart';

import '../config/app_config.dart';

class SocialService {
  final db = Supabase.instance.client;
  String get userId => db.auth.currentUser!.id;
  Future<List<Map<String, dynamic>>> posts() async => await db
      .from('posts')
      .select('id,user_id,job_id,caption,created_at')
      .order('created_at', ascending: false)
      .limit(30);
  Future<List<Map<String, dynamic>>> likes(String id) async =>
      await db.from('likes').select('user_id').eq('post_id', id);
  Future<List<Map<String, dynamic>>> comments(String id) async => await db
      .from('comments')
      .select('id,user_id,content,created_at')
      .eq('post_id', id)
      .order('created_at')
      .limit(100);
  Future<void> publish(String jobId, String caption) async {
    await db.from('posts').insert({
      'user_id': userId,
      'job_id': jobId,
      'caption': caption,
    });
  }

  Future<void> remove(String id) async {
    await db.from('posts').delete().eq('id', id).eq('user_id', userId);
  }

  Future<void> like(String id, bool liked) async {
    if (liked) {
      await db.from('likes').delete().eq('post_id', id).eq('user_id', userId);
    } else {
      await db.from('likes').insert({'post_id': id, 'user_id': userId});
    }
  }

  Future<void> comment(String id, String content) async {
    await db.from('comments').insert({
      'post_id': id,
      'user_id': userId,
      'content': content,
    });
  }

  Future<Uint8List> image(String jobId) async {
    if (!RegExp(r'^[0-9a-fA-F-]{36}$').hasMatch(jobId)) {
      throw const FormatException('ID inválido');
    }
    final client = http.Client();
    try {
      final req = http.Request(
        'GET',
        Uri.parse('${AppConfig.apiBaseUrl}/api/v1/jobs/$jobId/result'),
      )..followRedirects = false;
      req.headers.addAll({
        'Authorization': 'Bearer ${db.auth.currentSession!.accessToken}',
        'Accept': 'image/png',
      });
      final response = await client.send(req).timeout(AppConfig.requestTimeout);
      if (response.statusCode != 200 ||
          !(response.headers['content-type'] ?? '').startsWith('image/png')) {
        throw StateError('Imagen no disponible');
      }
      final builder = BytesBuilder();
      await for (final chunk in response.stream.timeout(
        AppConfig.requestTimeout,
      )) {
        if (builder.length + chunk.length > 50 * 1024 * 1024) {
          throw const FormatException('Imagen demasiado grande');
        }
        builder.add(chunk);
      }
      final bytes = builder.takeBytes();
      if (bytes.length < 8 ||
          bytes[0] != 137 ||
          bytes[1] != 80 ||
          bytes[2] != 78 ||
          bytes[3] != 71) {
        throw const FormatException('PNG inválido');
      }
      return bytes;
    } finally {
      client.close();
    }
  }
}
