import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../../providers/auth_provider.dart';
import '../../models/job_history.dart';
import '../../services/history_service.dart';
import 'job_detail_screen.dart';

class HistoryScreen extends StatefulWidget {
  const HistoryScreen({super.key});
  @override
  State<HistoryScreen> createState() => _HistoryScreenState();
}

class _HistoryScreenState extends State<HistoryScreen> {
  final _service = HistoryService();
  final _jobs = <JobHistory>[];
  bool _busy = false, _more = true;
  String? _error;
  @override
  void initState() {
    super.initState();
    _load(true);
  }

  Future<void> _load(bool reset) async {
    if (_busy) {
      return;
    }
    final session = context.read<AuthProvider>().session;
    if (session == null) {
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final rows = await _service.list(
        session.accessToken,
        session.user.id,
        offset: reset ? 0 : _jobs.length,
      );
      if (!mounted ||
          context.read<AuthProvider>().session?.user.id != session.user.id) {
        return;
      }
      setState(() {
        if (reset) {
          _jobs.clear();
        }
        _jobs.addAll(rows);
        _more = rows.length == 20;
      });
    } catch (_) {
      if (mounted) {
        setState(
          () => _error = 'No se pudo consultar el historial. Reintenta.',
        );
      }
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) => ListView(
    padding: const EdgeInsets.all(16),
    children: [
      Row(
        children: [
          Expanded(
            child: Text(
              'Mi historial',
              style: Theme.of(context).textTheme.headlineSmall,
            ),
          ),
          IconButton(
            tooltip: 'Actualizar',
            onPressed: _busy ? null : () => _load(true),
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      if (_busy) const LinearProgressIndicator(),
      if (_error != null) Text(_error!),
      if (!_busy && _error == null && _jobs.isEmpty)
        const Text('Todavía no tienes solicitudes.'),
      for (final job in _jobs)
        Card(
          child: ListTile(
            leading: Icon(
              job.successful ? Icons.check_circle_outline : Icons.info_outline,
            ),
            title: Text(job.label),
            subtitle: Text('${job.status}\n${job.date}'),
            trailing: const Icon(Icons.chevron_right),
            onTap: () => Navigator.of(context).push(
              MaterialPageRoute<void>(
                builder: (_) => JobDetailScreen(job: job),
              ),
            ),
          ),
        ),
      if (_more && !_busy && _jobs.isNotEmpty)
        OutlinedButton(
          onPressed: () => _load(false),
          child: const Text('Cargar más'),
        ),
    ],
  );
}
