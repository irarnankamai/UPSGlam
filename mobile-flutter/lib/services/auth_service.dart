import 'package:supabase_flutter/supabase_flutter.dart';

class AuthService {
  AuthService(this.client);
  final SupabaseClient client;
  Session? get session => client.auth.currentSession;
  Stream<AuthState> get changes => client.auth.onAuthStateChange;
  Future<AuthResponse> signIn(String email, String password) =>
      client.auth.signInWithPassword(email: email, password: password);
  Future<AuthResponse> register(String email, String password) =>
      client.auth.signUp(email: email, password: password);
  Future<void> signOut() => client.auth.signOut(scope: SignOutScope.local);
}
