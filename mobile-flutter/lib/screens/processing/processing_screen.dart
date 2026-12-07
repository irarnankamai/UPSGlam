import 'dart:typed_data';

import 'package:material_ui/material_ui.dart';
import 'package:provider/provider.dart';
import 'package:image_picker/image_picker.dart';

import '../../config/app_config.dart';
import '../../providers/auth_provider.dart';
import '../../services/processing_service.dart';

class ProcessingScreen extends StatefulWidget {
  const ProcessingScreen({super.key});
  @override
  State<ProcessingScreen> createState() => _ProcessingScreenState();
}

class _ProcessingScreenState extends State<ProcessingScreen> {
  static const filters = {
    'mean': 'Media',
    'sharpen': 'Sharpen',
    'laplacian': 'Laplaciano',
    'gaussian': 'Gaussiano',
    'sepia': 'Sepia',
    'ups': 'Institucional UPS',
  };
  Uint8List? _image;
  ProcessingResult? _result;
  String _filter = 'mean';
  String? _error;
  bool _busy = false;
  double _opacity = .85, _logoWidth = .25;
  Future<void> _pick() async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final file = await ImagePicker().pickImage(source: ImageSource.gallery);
      if (file == null || !mounted) return;
      if (await file.length() > AppConfig.maxImageBytes) {
        throw const FormatException('La imagen supera 20 MiB.');
      }
      final bytes = await file.readAsBytes();
      if (!mounted) return;
      setState(() {
        _image = bytes;
        _result = null;
      });
    } catch (e) {
      if (mounted) {
        setState(
          () => _error = 'No se pudo seleccionar la imagen. Verifica el archivo y su tamaño.',
        );
      }
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  Future<void> _process() async {
    final session = context.read<AuthProvider>().session;
    final image = _image;
    if (session == null || image == null || _busy) return;
    setState(() {
      _busy = true;
      _error = null;
      _result = null;
    });
    try {
      final result = await ProcessingService().process(
        token: session.accessToken,
        userId: session.user.id,
        bytes: image,
        filter: _filter,
        opacity: _opacity,
        logoWidth: _logoWidth,
      );
      if (!mounted ||
          context.read<AuthProvider>().session?.user.id != session.user.id) {
        return;
      }
      setState(() => _result = result);
    } catch (e) {
      if (mounted) {
        setState(
          () => _error = e is FormatException
              ? e.message
              : e is StateError
              ? e.message
              : 'No se pudo completar la solicitud. Verifica la conexión y el historial antes de reintentar.',
        );
      }
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final result = _result;
    final metrics = result?.job['metrics'] as Map<String, dynamic>?;
    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        Text(
          'Procesar imagen',
          style: Theme.of(context).textTheme.headlineSmall,
        ),
        const SizedBox(height: 12),
        OutlinedButton.icon(
          onPressed: _busy ? null : _pick,
          icon: const Icon(Icons.image_outlined),
          label: const Text('Seleccionar fotografía'),
        ),
        const Text('JPEG o PNG · Máximo 20 MiB · 4096 × 4096'),
        if (_image != null) ...[
          const SizedBox(height: 12),
          const Text('Original'),
          Image.memory(
            _image!,
            height: 220,
            fit: BoxFit.contain,
            errorBuilder: (_, error, stack) =>
                const Text('No se puede mostrar esta imagen.'),
          ),
        ],
        const SizedBox(height: 16),
        const Text('Filtro CUDA'),
        Wrap(
          spacing: 8,
          children: filters.entries
              .map(
                (f) => ChoiceChip(
                  label: Text(f.value),
                  selected: _filter == f.key,
                  onSelected: _busy
                      ? null
                      : (_) => setState(() {
                          _filter = f.key;
                          _result = null;
                        }),
                ),
              )
              .toList(),
        ),
        if (_filter == 'ups') ...[
          Text('Opacidad: ${(_opacity * 100).round()}%'),
          Slider(
            value: _opacity,
            onChanged: _busy
                ? null
                : (v) => setState(() {
                    _opacity = v;
                    _result = null;
                  }),
          ),
          Text('Ancho relativo: ${(_logoWidth * 100).round()}%'),
          Slider(
            value: _logoWidth,
            min: .05,
            max: .50,
            onChanged: _busy
                ? null
                : (v) => setState(() {
                    _logoWidth = v;
                    _result = null;
                  }),
          ),
        ],
        const SizedBox(height: 12),
        FilledButton.icon(
          onPressed: _busy || _image == null ? null : _process,
          icon: const Icon(Icons.memory),
          label: const Text('Procesar con GPU'),
        ),
        if (_busy) const LinearProgressIndicator(),
        if (_error != null)
          Text(
            _error!,
            style: TextStyle(color: Theme.of(context).colorScheme.error),
          ),
        if (result != null && metrics != null) ...[
          const SizedBox(height: 20),
          const Text('Resultado PNG verificado'),
          Image.memory(result.bytes, height: 260, fit: BoxFit.contain),
          Text('GPU: ${result.job['gpu_name']}'),
          Text('Solicitud: ${result.job['job_id']}'),
          Text('Usuario: ${result.job['user_id']}'),
          Text('Filtro: ${result.job['filter']}'),
          Text('Estado: ${result.job['status']}'),
          Text('Dimensiones: ${metrics['width']} × ${metrics['height']}'),
          Text('Bloque: ${metrics['block']}'),
          Text('Grilla: ${metrics['grid']}'),
          Text('Hilos totales: ${metrics['total_threads']}'),
          Text('Kernel CUDA: ${metrics['kernel_ms']} ms'),
          Text('Procesamiento Python: ${metrics['processing_ms']} ms'),
        ],
      ],
    );
  }
}
