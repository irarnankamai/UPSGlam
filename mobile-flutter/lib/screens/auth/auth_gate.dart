import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../../providers/auth_provider.dart';
import '../home/home_screen.dart';
import 'login_screen.dart';

class AuthGate extends StatelessWidget {
  const AuthGate({super.key});
  @override
  Widget build(BuildContext context) {
    final session = context.watch<AuthProvider>().session;
    return session == null
        ? const LoginScreen()
        : HomeScreen(key: ValueKey(session.user.id));
  }
}
