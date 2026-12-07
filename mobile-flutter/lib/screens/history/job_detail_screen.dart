import 'dart:typed_data';

import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';

import '../../providers/auth_provider.dart';
import '../../models/job_history.dart';
import '../../services/history_service.dart';
import '../../services/social_service.dart';

class JobDetailScreen extends StatefulWidget {
  final JobHistory job;
  const JobDetailScreen({super.key, required this.job});
  @override
  State<JobDetailScreen> createState() => _JobDetailScreenState();
}

class _JobDetailScreenState extends State<JobDetailScreen> {
  late Future<(JobHistory, Uint8List?)> _result;
  @override
  void initState() {
    super.initState();
    _result = _load();
  }

  Future<(JobHistory, Uint8List?)> _load() async {
    final session = context.read<AuthProvider>().session;
    if (session == null || session.user.id != widget.job.userId) {
      throw StateError('Sesión inválida');
    }
    final service = HistoryService();
    final job = await service.detail(session.accessToken, widget.job);
    final bytes = job.successful
        ? await service.download(session.accessToken, job)
        : null;
    return (job, bytes);
  }

  bool _publishing = false;
  Future<void> _publish(JobHistory job) async {
    if (_publishing) {
      return;
    }

    String description = '';

    final caption = await showDialog<String>(
      context: context,
      barrierDismissible: false,
      builder: (dialogContext) {
        return AlertDialog(
          title: const Text('Publicar fotografía'),
          content: TextField(
            maxLength: 1000,
            minLines: 2,
            maxLines: 4,
            onChanged: (value) {
              description = value;
            },
            decoration: const InputDecoration(
              labelText: 'Descripción',
              hintText: 'Describe tu fotografía',
            ),
          ),
          actions: [
            TextButton(
              onPressed: () {
                Navigator.of(dialogContext).pop();
              },
              child: const Text('Cancelar'),
            ),
            FilledButton(
              onPressed: () {
                FocusScope.of(dialogContext).unfocus();

                Navigator.of(dialogContext).pop(description.trim());
              },
              child: const Text('Publicar'),
            ),
          ],
        );
      },
    );

    if (!mounted || caption == null) {
      return;
    }

    final session = context.read<AuthProvider>().session;

    if (session == null || session.user.id != job.userId) {
      return;
    }

    setState(() {
      _publishing = true;
    });

    try {
      await SocialService().publish(job.id, caption);

      if (!mounted) {
        return;
      }

      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Fotografía publicada correctamente')),
      );
    } catch (_) {
      if (!mounted) {
        return;
      }

      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('No se pudo publicar. Comprueba si ya está publicada.'),
        ),
      );
    } finally {
      if (mounted) {
        setState(() {
          _publishing = false;
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final session = context.watch<AuthProvider>().session;
    if (session?.user.id != widget.job.userId) {
      return const Scaffold(body: Center(child: Text('Sesión finalizada')));
    }
    return Scaffold(
      appBar: AppBar(title: const Text('Detalle de solicitud')),
      body: FutureBuilder<(JobHistory, Uint8List?)>(
        future: _result,
        builder: (context, snapshot) {
          if (snapshot.connectionState != ConnectionState.done) {
            return const Center(child: CircularProgressIndicator());
          }
          if (snapshot.hasError || !snapshot.hasData) {
            return Center(
              child: FilledButton(
                onPressed: () => setState(() => _result = _load()),
                child: const Text('Reintentar consulta'),
              ),
            );
          }
          final (job, bytes) = snapshot.data!;
          final d = job.data;
          return ListView(
            padding: const EdgeInsets.all(16),
            children: [
              Text(job.label, style: Theme.of(context).textTheme.headlineSmall),
              if (bytes != null) ...[
                Image.memory(bytes, height: 300, fit: BoxFit.contain),
                const Text('PNG verificado mediante SHA-256'),
                FilledButton(
                  onPressed: _publishing ? null : () => _publish(job),
                  child: const Text('Publicar en comunidad'),
                ),
              ],
              for (final entry in <String, Object?>{
                'Solicitud': job.id,
                'Usuario': job.userId,
                'Estado': job.status,
                'Fecha': job.date,
                'GPU': d['gpu_name'],
                'Dimensiones': d['width'] == null
                    ? null
                    : "${d['width']} × ${d['height']}",
                'Bloque': d['block_x'] == null
                    ? null
                    : "${d['block_x']} × ${d['block_y']} × ${d['block_z']}",
                'Grilla': d['grid_x'] == null
                    ? null
                    : "${d['grid_x']} × ${d['grid_y']} × ${d['grid_z']}",
                'Hilos': d['total_threads'],
                'Kernel CUDA (ms)': d['kernel_ms'],
                'Python (ms)': d['processing_ms'],
                'Parámetros': d['parameters'],
                'Bytes': d['output_bytes'],
                'SHA-256': d['output_sha256'],
                'Error': d['error_code'],
                'Mensaje': d['error_message'],
              }.entries)
                if (entry.value != null)
                  Padding(
                    padding: const EdgeInsets.symmetric(vertical: 4),
                    child: Text('${entry.key}: ${entry.value}'),
                  ),
            ],
          );
        },
      ),
    );
  }
}
