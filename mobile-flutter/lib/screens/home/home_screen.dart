import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../../providers/auth_provider.dart';
import '../../services/identity_service.dart';
import '../../services/system_service.dart';
import '../processing/processing_screen.dart';
import '../history/history_screen.dart';
import '../social/community_screen.dart';

class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key});
  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  int _index = 0;
  late Future<void> _connection;
  @override
  void initState() {
    super.initState();
    _connection = _verify();
  }

  Future<void> _verify() async {
    final session = context.read<AuthProvider>().session!;
    await SystemService().getStatus();
    await IdentityService().verify(session.accessToken, session.user.id);
  }

  @override
  Widget build(BuildContext context) {
    final auth = context.watch<AuthProvider>();
    final session = auth.session!;
    return Scaffold(
      appBar: AppBar(
        title: const Text('UPSGlam'),
        actions: [
          IconButton(
            tooltip: 'Cerrar sesión',
            onPressed: auth.busy ? null : auth.signOut,
            icon: const Icon(Icons.logout),
          ),
        ],
      ),
      body: _index == 1
          ? const SafeArea(child: ProcessingScreen())
          : _index == 2
          ? SafeArea(child: HistoryScreen(key: ValueKey(session.user.id)))
          : _index == 3
          ? SafeArea(child: CommunityScreen(key: ValueKey(session.user.id)))
          : SafeArea(
              child: ListView(
                padding: const EdgeInsets.all(20),
                children: [
                  if (auth.error != null) Text(auth.error!),
                  if (_index == 0) ...[
                    Text(
                      'Bienvenido',
                      style: Theme.of(context).textTheme.headlineMedium,
                    ),
                    Text(session.user.email ?? ''),
                    const SizedBox(height: 20),
                    FutureBuilder<void>(
                      future: _connection,
                      builder: (context, snapshot) {
                        if (snapshot.connectionState != ConnectionState.done) {
                          return const Center(
                            child: CircularProgressIndicator(),
                          );
                        }
                        return Card(
                          child: ListTile(
                            leading: Icon(
                              snapshot.hasError
                                  ? Icons.error_outline
                                  : Icons.verified_user,
                            ),
                            title: Text(
                              snapshot.hasError
                                  ? 'Conexión no verificada'
                                  : 'Backend e identidad verificados',
                            ),
                            trailing: IconButton(
                              tooltip: 'Reintentar',
                              onPressed: () =>
                                  setState(() => _connection = _verify()),
                              icon: const Icon(Icons.refresh),
                            ),
                          ),
                        );
                      },
                    ),
                    const SizedBox(height: 16),
                    Card(
                      child: Padding(
                        padding: const EdgeInsets.all(20),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            const Icon(Icons.memory, size: 42),
                            Text(
                              'Procesamiento paralelo GPU',
                              style: Theme.of(context).textTheme.titleLarge,
                            ),
                            const Text('Seis filtros CUDA'),
                            const SizedBox(height: 12),
                            FilledButton(
                              onPressed: () => setState(() => _index = 1),
                              child: const Text('Crear imagen'),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ] else if (_index == 4) ...[
                    const Icon(Icons.account_circle, size: 72),
                    Text(session.user.email ?? '', textAlign: TextAlign.center),
                    const SizedBox(height: 16),
                    FilledButton(
                      onPressed: auth.busy ? null : auth.signOut,
                      child: const Text('Cerrar sesión'),
                    ),
                  ] else ...[
                    Icon(
                      _index == 1 ? Icons.image_outlined : Icons.history,
                      size: 72,
                    ),
                    Text(
                      _index == 1 ? 'Procesamiento' : 'Historial',
                      textAlign: TextAlign.center,
                      style: Theme.of(context).textTheme.headlineSmall,
                    ),
                    const Text(
                      'Módulo pendiente de implementación',
                      textAlign: TextAlign.center,
                    ),
                  ],
                ],
              ),
            ),
      bottomNavigationBar: NavigationBar(
        selectedIndex: _index,
        onDestinationSelected: (index) => setState(() => _index = index),
        destinations: const [
          NavigationDestination(
            icon: Icon(Icons.home_outlined),
            label: 'Inicio',
          ),
          NavigationDestination(
            icon: Icon(Icons.add_photo_alternate_outlined),
            label: 'Crear',
          ),
          NavigationDestination(icon: Icon(Icons.history), label: 'Historial'),
          NavigationDestination(
            icon: Icon(Icons.people_outline),
            label: 'Comunidad',
          ),
          NavigationDestination(
            icon: Icon(Icons.person_outline),
            label: 'Perfil',
          ),
        ],
      ),
    );
  }
}
