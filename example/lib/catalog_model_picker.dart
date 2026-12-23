import 'dart:io';

import 'package:flutter/material.dart';

import 'ar_model_catalog.dart';

class CatalogModelPicker extends StatefulWidget {
  const CatalogModelPicker({super.key, required this.catalog});

  final ArModelCatalog catalog;

  @override
  State<CatalogModelPicker> createState() => _CatalogModelPickerState();
}

class _CatalogModelPickerState extends State<CatalogModelPicker> {
  final _models = <String, CatalogModel>{};
  String? _cursor;
  String? _error;
  bool _loading = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  String _modelSize(CatalogModel model) {
    final size = model.dimensionsMeters;
    int cm(double meters) => (meters * 100).round();
    if (size == null) return '${cm(model.targetWidthMeters)} cm wide';
    return '${cm(size.width)} W × ${cm(size.height)} H × ${cm(size.length)} L cm';
  }

  Future<void> _load({bool refresh = false}) async {
    if (_loading) return;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final page = await widget.catalog.page(after: refresh ? null : _cursor);
      if (!mounted) return;
      setState(() {
        if (refresh) _models.clear();
        for (final model in page.models) {
          _models[model.id] = model;
        }
        _cursor = page.nextCursor;
      });
    } catch (error) {
      if (!mounted) return;
      final message = switch (error) {
        FormatException() => error.message,
        HttpException() => error.message,
        _ => 'Could not reach the model catalog.',
      };
      setState(() => _error = message);
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  @override
  Widget build(BuildContext context) => AlertDialog(
    title: const Text('Catalog Models'),
    content: SizedBox(
      width: 360,
      height: 320,
      child: Column(
        children: [
          if (_loading) const LinearProgressIndicator(),
          if (_error != null)
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 12),
              child: Text(_error!),
            ),
          Expanded(
            child: ListView(
              children: [
                if (!_loading && _error == null && _models.isEmpty)
                  const ListTile(title: Text('No models found.')),
                for (final model in _models.values)
                  ListTile(
                    title: Text(model.name),
                    subtitle: Text(_modelSize(model)),
                    onTap: () => Navigator.pop(context, model),
                  ),
              ],
            ),
          ),
          if (!_loading && _cursor != null && _error == null)
            TextButton(onPressed: _load, child: const Text('Load More')),
        ],
      ),
    ),
    actions: [
      if (!_loading && _error != null)
        TextButton(
          onPressed: () => _load(refresh: true),
          child: const Text('Refresh'),
        ),
      TextButton(
        onPressed: () => Navigator.pop(context),
        child: const Text('Close'),
      ),
    ],
  );
}
