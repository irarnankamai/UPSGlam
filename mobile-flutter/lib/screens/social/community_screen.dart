import 'dart:async';
import 'dart:typed_data';

import 'package:material_ui/material_ui.dart';
import 'package:supabase_flutter/supabase_flutter.dart';

import '../../services/social_service.dart';

class CommunityScreen extends StatefulWidget {
  const CommunityScreen({super.key});
  @override
  State<CommunityScreen> createState() => _CommunityScreenState();
}

class _CommunityScreenState extends State<CommunityScreen> {
  final service = SocialService();
  late final RealtimeChannel channel;
  late Future<List<Map<String, dynamic>>> rows;
  Timer? debounce;
  bool closing = false;
  String connection = 'Conectando Realtime';
  @override
  void initState() {
    super.initState();
    rows = service.posts();
    channel = service.db.channel(
      'community-${service.userId}-${DateTime.now().microsecondsSinceEpoch}',
    );
    for (final table in ['posts', 'likes', 'comments']) {
      channel.onPostgresChanges(
        event: PostgresChangeEvent.all,
        schema: 'public',
        table: table,
        callback: (_) {
          if (closing || !mounted) {
            return;
          }
          debounce?.cancel();
          debounce = Timer(const Duration(milliseconds: 200), refresh);
        },
      );
    }
    channel.subscribe((status, error) {
      if (!closing && mounted) {
        setState(
          () => connection = status == RealtimeSubscribeStatus.subscribed
              ? 'Realtime conectado'
              : 'Realtime: ${status.name}',
        );
        if (status == RealtimeSubscribeStatus.subscribed) {
          refresh();
        }
      }
    });
  }

  void refresh() {
    if (closing || !mounted) {
      return;
    }
    final next = service.posts();
    setState(() {
      rows = next;
    });
  }

  @override
  void dispose() {
    closing = true;
    debounce?.cancel();
    unawaited(closeChannel());
    super.dispose();
  }

  Future<void> closeChannel() async {
    try {
      await service.db.removeChannel(channel);
    } catch (e) {
      debugPrint('REALTIME_CLOSE_ERROR: ${e.runtimeType}');
    }
  }

  @override
  Widget build(BuildContext context) => Column(
    children: [
      ListTile(
        title: const Text('Comunidad UPSGlam'),
        subtitle: Text(connection),
        trailing: IconButton(
          onPressed: refresh,
          icon: const Icon(Icons.refresh),
        ),
      ),
      Expanded(
        child: FutureBuilder<List<Map<String, dynamic>>>(
          future: rows,
          builder: (context, snapshot) {
            if (snapshot.hasError) {
              return Center(
                child: FilledButton(
                  onPressed: refresh,
                  child: const Text('Reintentar'),
                ),
              );
            }
            if (!snapshot.hasData) {
              return const Center(child: CircularProgressIndicator());
            }
            final posts = snapshot.data!;
            if (posts.isEmpty) {
              return const Center(child: Text('No hay publicaciones.'));
            }
            return ListView.builder(
              itemCount: posts.length,
              itemBuilder: (context, i) => _PostCard(
                key: ValueKey(posts[i]['id']),
                post: posts[i],
                service: service,
                revision: rows,
                onChanged: refresh,
              ),
            );
          },
        ),
      ),
    ],
  );
}

class _PostCard extends StatefulWidget {
  final Map<String, dynamic> post;
  final SocialService service;
  final Object revision;
  final VoidCallback onChanged;
  const _PostCard({
    super.key,
    required this.post,
    required this.service,
    required this.revision,
    required this.onChanged,
  });
  @override
  State<_PostCard> createState() => _PostCardState();
}

class _PostCardState extends State<_PostCard> {
  final controller = TextEditingController();
  late Future<Uint8List> image;
  late Future<(List<Map<String, dynamic>>, List<Map<String, dynamic>>)>
  interactions;
  bool busy = false;
  String get id => widget.post['id'] as String;
  Future<(List<Map<String, dynamic>>, List<Map<String, dynamic>>)>
  load() async =>
      (await widget.service.likes(id), await widget.service.comments(id));
  @override
  void initState() {
    super.initState();
    image = widget.service.image(widget.post['job_id'] as String);
    interactions = load();
  }

  @override
  void didUpdateWidget(covariant _PostCard oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.revision != widget.revision) {
      interactions = load();
    }
  }

  @override
  void dispose() {
    controller.dispose();
    super.dispose();
  }

  Future<void> act(Future<void> Function() action) async {
    if (!mounted || busy) {
      return;
    }

    setState(() => busy = true);

    try {
      await action();
    } on PostgrestException catch (e) {
      debugPrint('SOCIAL_DATABASE_ERROR: ${e.code}');

      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text(
              'No se pudo confirmar la operación. '
              'Comprueba las interacciones antes de reintentar.',
            ),
          ),
        );
      }
    } catch (e) {
      debugPrint('SOCIAL_ACTION_ERROR: ${e.runtimeType}');

      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('No se pudo confirmar la operación.')),
        );
      }
    } finally {
      if (mounted) {
        setState(() {
          busy = false;
          interactions = load();
        });
      }
    }

    if (mounted) {
      widget.onChanged();
    }
  }

  @override
  Widget build(BuildContext context) => Card(
    child: Padding(
      padding: const EdgeInsets.all(12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          ListTile(
            leading: const Icon(Icons.account_circle),
            title: Text(
              widget.post['user_id'] == widget.service.userId
                  ? 'Mi publicación'
                  : 'Usuario ${widget.post['user_id'].toString().substring(0, 8)}',
            ),
            trailing: widget.post['user_id'] == widget.service.userId
                ? IconButton(
                    tooltip: 'Eliminar publicación',
                    onPressed: busy
                        ? null
                        : () async {
                            final ok = await showDialog<bool>(
                              context: context,
                              builder: (ctx) => AlertDialog(
                                title: const Text('¿Retirar publicación?'),
                                actions: [
                                  TextButton(
                                    onPressed: () => Navigator.pop(ctx, false),
                                    child: const Text('Cancelar'),
                                  ),
                                  TextButton(
                                    onPressed: () => Navigator.pop(ctx, true),
                                    child: const Text('Retirar'),
                                  ),
                                ],
                              ),
                            );
                            if (ok == true && mounted) {
                              await act(() => widget.service.remove(id));
                            }
                          },
                    icon: const Icon(Icons.delete_outline),
                  )
                : null,
          ),
          Text(widget.post['caption']?.toString() ?? ''),
          FutureBuilder<Uint8List>(
            future: image,
            builder: (context, s) {
              if (s.hasError) {
                return TextButton(
                  onPressed: () {
                    final next = widget.service.image(
                      widget.post['job_id'] as String,
                    );
                    setState(() {
                      image = next;
                    });
                  },
                  child: const Text('Reintentar imagen'),
                );
              }
              if (!s.hasData) {
                return const Center(child: CircularProgressIndicator());
              }
              return Center(
                child: Image.memory(s.data!, height: 260, fit: BoxFit.contain),
              );
            },
          ),
          FutureBuilder(
            future: interactions,
            builder: (context, s) {
              if (s.hasError) {
                return TextButton(
                  onPressed: () {
                    final next = load();
                    setState(() {
                      interactions = next;
                    });
                  },
                  child: const Text('Reintentar interacciones'),
                );
              }
              if (!s.hasData) {
                return const LinearProgressIndicator();
              }
              final (likes, comments) = s.data!;
              final liked = likes.any(
                (l) => l['user_id'] == widget.service.userId,
              );
              return Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    children: [
                      IconButton(
                        onPressed: busy
                            ? null
                            : () => act(() => widget.service.like(id, liked)),
                        icon: Icon(
                          liked ? Icons.favorite : Icons.favorite_border,
                        ),
                      ),
                      Text('${likes.length} likes'),
                      const SizedBox(width: 16),
                      Text('${comments.length} comentarios'),
                    ],
                  ),
                  for (final c in comments)
                    Padding(
                      padding: const EdgeInsets.symmetric(vertical: 4),
                      child: Text(
                        '${c['user_id'] == widget.service.userId ? 'Yo' : 'Usuario ${c['user_id'].toString().substring(0, 8)}'}: ${c['content']}',
                      ),
                    ),
                  TextField(
                    controller: controller,
                    maxLength: 1000,
                    decoration: const InputDecoration(labelText: 'Comentario'),
                  ),
                  FilledButton(
                    onPressed: busy
                        ? null
                        : () {
                            final text = controller.text.trim();
                            if (text.isNotEmpty) {
                              unawaited(
                                act(() async {
                                  await widget.service.comment(id, text);
                                  if (mounted) {
                                    controller.clear();
                                  }
                                }),
                              );
                            }
                          },
                    child: const Text('Comentar'),
                  ),
                ],
              );
            },
          ),
        ],
      ),
    ),
  );
}
