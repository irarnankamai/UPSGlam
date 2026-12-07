class JobHistory {
  final Map<String, dynamic> data;
  JobHistory(Map<String, dynamic> json) : data = Map.unmodifiable(json) {
    if (!RegExp(
      r'^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$',
    ).hasMatch(id)) {
      throw const FormatException('Identificador inválido.');
    }
  }
  String get id => data['id'] as String;
  String get userId => data['user_id'] as String;
  String get status => data['status'] as String;
  String get filter => data['filter'] as String;
  bool get successful => status == 'SUCCESS';
  String get label =>
      const {
        'mean': 'Media',
        'sharpen': 'Sharpen',
        'laplacian': 'Laplaciano',
        'gaussian': 'Gaussiano',
        'sepia': 'Sepia',
        'ups': 'Institucional UPS',
      }[filter] ??
      filter;
  String get date =>
      DateTime.parse(data['created_at'] as String)
          .toLocal()
          .toString()
          .split('.')
          .first;
}
