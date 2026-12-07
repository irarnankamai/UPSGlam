import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';
import 'package:supabase_flutter/supabase_flutter.dart';

import 'package:upsglam/providers/auth_provider.dart';
import 'package:upsglam/services/auth_service.dart';
import 'package:upsglam/main.dart';

class OfflineAuthService extends Fake implements AuthService {
  @override
  Session? get session => null;

  @override
  Stream<AuthState> get changes => const Stream<AuthState>.empty();
}

void main() {
  Future<void> mount(WidgetTester tester) async {
    final service = OfflineAuthService();

    await tester.pumpWidget(
      ChangeNotifierProvider<AuthProvider>(
        create: (_) => AuthProvider(service),
        child: const UpsGlamApp(),
      ),
    );

    await tester.pump();
  }

  testWidgets('Muestra inicio de sesión', (tester) async {
    await mount(tester);

    expect(find.text('UPSGlam'), findsOneWidget);

    expect(find.text('Correo electrónico'), findsOneWidget);

    expect(find.byType(TextFormField), findsNWidgets(2));
  });

  testWidgets('Rechaza formulario vacío', (tester) async {
    await mount(tester);

    final button = find.widgetWithText(FilledButton, 'Iniciar sesión');

    await tester.ensureVisible(button);
    await tester.tap(button);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 500));

    expect(find.text('Ingresa un correo válido'), findsOneWidget);

    expect(find.text('Ingresa tu contraseña'), findsOneWidget);
  });

  testWidgets('Permite cambiar a registro', (tester) async {
    await mount(tester);

    final registerButton = find.text('¿No tienes cuenta? Regístrate');

    await tester.ensureVisible(registerButton);
    await tester.tap(registerButton);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 500));

    expect(find.text('Crear cuenta'), findsOneWidget);

    expect(find.text('Registrarme'), findsOneWidget);

    expect(find.text('Ya tengo una cuenta'), findsOneWidget);
  });
}
