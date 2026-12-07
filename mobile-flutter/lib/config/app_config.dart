class AppConfig {
  AppConfig._();

  static const String appName = 'UPSGlam';
  static const String appVersion = '1.0.0';

  static const String supabaseUrl = String.fromEnvironment('SUPABASE_URL');

  static const String supabasePublishableKey = String.fromEnvironment(
    'SUPABASE_PUBLISHABLE_KEY',
  );

  static const String apiBaseUrl = String.fromEnvironment(
    'API_BASE_URL',
    defaultValue: 'http://10.0.2.2:8080',
  );

  static const Duration requestTimeout = Duration(seconds: 30);

  static const Duration processingTimeout = Duration(seconds: 180);

  static const int maxImageBytes = 20 * 1024 * 1024;
  static const int maxImageWidth = 4096;
  static const int maxImageHeight = 4096;

  static void validate() {
    final supabaseUri = Uri.tryParse(supabaseUrl);
    final apiUri = Uri.tryParse(apiBaseUrl);

    if (supabaseUri == null ||
        supabaseUri.scheme != 'https' ||
        supabaseUri.host.isEmpty) {
      throw StateError('URL de Supabase inválida.');
    }

    if (!supabasePublishableKey.startsWith('sb_publishable_')) {
      throw StateError('Clave pública de Supabase inválida.');
    }

    if (apiUri == null || apiUri.host.isEmpty) {
      throw StateError('URL del backend inválida.');
    }

    final secureApi = apiUri.scheme == 'https';

    final emulatorApi = apiUri.scheme == 'http' && apiUri.host == '10.0.2.2';

    if (!secureApi && !emulatorApi) {
      throw StateError('Conexión al backend no permitida.');
    }
  }
}
