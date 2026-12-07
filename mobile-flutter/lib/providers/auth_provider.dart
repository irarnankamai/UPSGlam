import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:supabase_flutter/supabase_flutter.dart';

import '../services/auth_service.dart';

class AuthProvider extends ChangeNotifier {
  AuthProvider(this.service) : session = service.session {
    _subscription = service.changes.listen(
      (event) {
        session = event.session;
        if (!_disposed) notifyListeners();
      },
      onError: (Object error) {
        session = service.session;
        if (!_disposed) notifyListeners();
      },
    );
  }
  final AuthService service;
  late final StreamSubscription<AuthState> _subscription;
  Session? session;
  bool busy = false;
  bool _disposed = false;
  String? error;
  Future<bool> submit(
    String email,
    String password, {
    required bool register,
  }) async {
    if (busy) return false;
    busy = true;
    error = null;
    notifyListeners();
    try {
      final response = register
          ? await service.register(email, password)
          : await service.signIn(email, password);
      session = response.session;
      return true;
    } on AuthException {
      error = register
          ? 'No se pudo registrar la cuenta. Verifica los datos.'
          : 'No se pudo iniciar sesión. Verifica tus credenciales.';
      return false;
    } catch (_) {
      error = 'No se pudo conectar con el servicio de autenticación.';
      return false;
    } finally {
      busy = false;
      if (!_disposed) notifyListeners();
    }
  }

  Future<void> signOut() async {
    if (busy) return;
    busy = true;
    error = null;
    notifyListeners();
    try {
      await service.signOut();
      session = null;
    } catch (_) {
      error = 'No se pudo cerrar la sesión. Intenta nuevamente.';
    } finally {
      busy = false;
      if (!_disposed) notifyListeners();
    }
  }

  @override
  void dispose() {
    _disposed = true;
    unawaited(_subscription.cancel());
    super.dispose();
  }
}
