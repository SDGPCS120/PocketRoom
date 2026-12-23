import 'dart:async';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'package:cool_ar/cool_ar.dart';

import 'ar_model_catalog.dart';
import 'catalog_model_picker.dart';
import 'drive_model_folder.dart';

void main() {
  runApp(const CoolARApp());
}

class CoolARApp extends StatelessWidget {
  const CoolARApp({super.key, this.catalog = defaultArModelCatalog});

  final ArModelCatalog catalog;

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Cool AR',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(
          seedColor: const Color(0xFF6750A4),
          brightness: Brightness.dark,
        ),
        useMaterial3: true,
      ),
      home: ARDemoScreen(catalog: catalog),
    );
  }
}

class ARDemoScreen extends StatefulWidget {
  const ARDemoScreen({super.key, required this.catalog});

  final ArModelCatalog catalog;

  @override
  State<ARDemoScreen> createState() => _ARDemoScreenState();
}

enum _LayoutAction { undo, redo, save, restore, reset, loadModel, catalog }

class _ARDemoScreenState extends State<ARDemoScreen> {
  static const _trackingRecoveryDelay = Duration(milliseconds: 400);
  static const _copyPrompt = 'Copy ready. Tap the floor.';
  final _session = ARSession();
  Timer? _trackingRecovery;

  bool get _canPlaceCube =>
      _sessionReady && _trackingState == ARTrackingState.tracking;

  bool _sessionReady = false;
  ARTrackingState _trackingState = ARTrackingState.paused;
  String? _lastError;
  final _placedObjects = <String, ARPlacedObject>{};
  String? _selectedId;
  bool _sceneCommandPending = false;
  ARSceneState _sceneState = (
    canUndo: false,
    canRedo: false,
    awaitingOrigin: false,
  );
  String? _loadingModel;
  bool get _modelLoading => _loadingModel != null;
  String? _modelPrompt;

  StreamSubscription<AREvent>? _eventSub;

  @override
  void initState() {
    super.initState();
    _eventSub = _session.events.listen(_onAREvent);
  }

  void _onAREvent(AREvent event) {
    if (!mounted) return;
    switch (event.type) {
      case AREventType.sessionReady:
        setState(() {
          _sessionReady = true;
          _lastError = null;
        });
      case AREventType.trackingStateChanged:
        final trackingState = event.trackingState;
        if (trackingState == null) return;

        _trackingRecovery?.cancel();
        if (trackingState == ARTrackingState.tracking) {
          _trackingRecovery = Timer(_trackingRecoveryDelay, () {
            setState(() => _trackingState = ARTrackingState.tracking);
          });
        } else {
          setState(() => _trackingState = trackingState);
        }
      case AREventType.objectPlaced:
        final object = event.placedObject;
        if (object == null) return;
        setState(() {
          _placedObjects[object.id] = object;
          _modelPrompt = null;
        });
      case AREventType.objectRemoved:
        setState(() {
          _placedObjects.remove(event.objectId);
          if (event.objectId == _selectedId) _selectedId = null;
        });
      case AREventType.selectionChanged:
        setState(() {
          _selectedId = event.objectId;
          if (_selectedId == null && _modelPrompt == _copyPrompt) {
            _modelPrompt = null;
          }
        });
      case AREventType.objectTransformed:
        final transform = event.objectTransform;
        if (transform != null && _placedObjects.containsKey(transform.id)) {
          setState(() {
            _placedObjects[transform.id] = (
              id: transform.id,
              position: transform.position,
            );
          });
        }
      case AREventType.objectsCleared:
        setState(() {
          _placedObjects.clear();
          _selectedId = null;
          _modelPrompt = null;
        });
      case AREventType.sceneChanged:
        final state = event.sceneState;
        if (state != null) setState(() => _sceneState = state);
      case AREventType.error:
        setState(() => _lastError = event.errorMessage);
    }
  }

  Future<void> _placeCube() async {
    if (!_canPlaceCube || _modelLoading) return;
    setState(() => _modelPrompt = 'Cube ready. Tap the floor.');
    try {
      await _session.placeObject(
        CubeConfig(
          color: _cubeColors[_placedObjects.length % _cubeColors.length],
          size: 0.1,
        ),
      );
    } on PlatformException catch (e) {
      if (mounted) {
        setState(() {
          _lastError = e.message;
        });
      }
    }
  }

  Future<void> _prepareModel({
    Uri? source,
    String? name,
    double widthMeters = 0.5,
  }) async {
    if (!_sessionReady || _modelLoading) return;
    final label = name ?? (source == null ? 'Chair' : 'Model');
    setState(() {
      _loadingModel = label.toLowerCase();
      _modelPrompt = null;
      _lastError = null;
    });
    try {
      final bounds = await _session.prepareModel(
        source: source,
        targetWidthMeters: widthMeters,
      );
      if (!mounted) return;
      setState(() {
        _modelPrompt =
            '$label ready (${(bounds.width * 100).round()} cm wide). Tap the floor.';
      });
    } on PlatformException catch (error) {
      if (mounted) setState(() => _lastError = error.message);
    } finally {
      if (mounted) setState(() => _loadingModel = null);
    }
  }

  Future<void> _loadModelLink() async {
    final form = GlobalKey<FormState>();
    String link = '';
    final source = await showDialog<Uri>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Load Model from Link'),
        content: Form(
          key: form,
          child: TextFormField(
            autofocus: true,
            keyboardType: TextInputType.url,
            autocorrect: false,
            decoration: const InputDecoration(
              labelText: 'GLB file or Google Drive folder link',
            ),
            onChanged: (value) => link = value.trim(),
            validator: (value) {
              final uri = Uri.tryParse(link);
              return uri != null && uri.scheme == 'https' && uri.host.isNotEmpty
                  ? null
                  : 'Enter an HTTPS file or folder link.';
            },
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () {
              if (form.currentState!.validate()) {
                Navigator.pop(context, Uri.parse(link));
              }
            },
            child: const Text('Load'),
          ),
        ],
      ),
    );
    if (mounted && source != null) await _prepareModelLink(source);
  }

  Future<void> _prepareModelLink(
    Uri source, {
    String? name,
    double widthMeters = 0.5,
  }) async {
    try {
      final folder = DriveModelFolder.fromLink(source);
      if (folder == null) {
        await _prepareModel(
          source: source,
          name: name,
          widthMeters: widthMeters,
        );
        return;
      }

      setState(() => _loadingModel = 'Drive folder');
      final List<DriveModelFile> files;
      try {
        files = await folder.list();
      } finally {
        if (mounted) setState(() => _loadingModel = null);
      }
      if (!mounted) return;
      if (files.isEmpty) {
        throw const FormatException(
          'No GLB files found in this folder. Put the model directly in the shared folder.',
        );
      }
      final file = files.length == 1
          ? files.single
          : await showDialog<DriveModelFile>(
              context: context,
              builder: (dialogContext) => SimpleDialog(
                title: const Text('Models in Folder'),
                children: [
                  for (final file in files)
                    SimpleDialogOption(
                      onPressed: () => Navigator.pop(dialogContext, file),
                      child: Text(file.name),
                    ),
                ],
              ),
            );
      if (!mounted || file == null) return;
      await _prepareModel(
        source: file.link,
        name: files.length == 1 && name != null ? name : file.displayName,
        widthMeters: widthMeters,
      );
    } on FormatException catch (error) {
      if (mounted) setState(() => _lastError = error.message);
    } on IOException {
      if (mounted) {
        setState(() => _lastError = 'Could not reach the Google Drive folder.');
      }
    } on TimeoutException {
      if (mounted) {
        setState(
          () => _lastError = 'Google Drive took too long to list the folder.',
        );
      }
    }
  }

  Future<void> _loadCatalogModel() async {
    final model = await showDialog<CatalogModel>(
      context: context,
      builder: (context) => CatalogModelPicker(catalog: widget.catalog),
    );
    if (mounted && model != null) {
      await _prepareModelLink(
        model.source,
        name: model.name,
        widthMeters: model.targetWidthMeters,
      );
    }
  }

  Future<void> _updateScene(Future<void> Function() command) async {
    if (_sceneCommandPending) return;
    setState(() {
      _sceneCommandPending = true;
      _lastError = null;
    });
    try {
      await command();
    } on PlatformException catch (error) {
      if (mounted) setState(() => _lastError = error.message);
    } finally {
      if (mounted) setState(() => _sceneCommandPending = false);
    }
  }

  Future<void> _editLayout(_LayoutAction action) => _updateScene(() async {
    switch (action) {
      case _LayoutAction.undo:
        await _session.undoScene();
      case _LayoutAction.redo:
        await _session.redoScene();
      case _LayoutAction.save:
        await _session.saveScene();
        if (mounted) {
          ScaffoldMessenger.of(
            context,
          ).showSnackBar(const SnackBar(content: Text('Layout saved')));
        }
      case _LayoutAction.restore:
        await _session.restoreSavedScene();
      case _LayoutAction.reset:
        await _session.resetScene();
      case _LayoutAction.loadModel:
        await _loadModelLink();
      case _LayoutAction.catalog:
        await _loadCatalogModel();
    }
  });

  @override
  void dispose() {
    _trackingRecovery?.cancel();
    _eventSub?.cancel();
    _session.dispose();
    super.dispose();
  }

  // Cycle through these colors for each placed cube.
  static const _cubeColors = [
    Color(0xFF4CAF50), // green
    Color(0xFF2196F3), // blue
    Color(0xFFF44336), // red
    Color(0xFFFF9800), // orange
    Color(0xFF9C27B0), // purple
    Color(0xFF00BCD4), // cyan
  ];

  String get _statusText {
    if (_lastError != null) return 'Error: $_lastError';
    if (!_sessionReady) return 'Starting AR session…';
    return switch (_trackingState) {
      ARTrackingState.tracking =>
        _modelLoading
            ? 'Loading $_loadingModel...'
            : _sceneState.awaitingOrigin
            ? 'Tap the floor to place the saved layout.'
            : _modelPrompt ??
                  (_selectedId == null
                      ? 'Tap a surface to place, or tap an object to select it'
                      : 'Drag to move. Pinch or twist with two fingers.'),
      ARTrackingState.paused =>
        'Move slowly over a well-lit floor with visible detail…',
      ARTrackingState.stopped =>
        'Tracking stopped. Reopen the demo if it does not recover.',
    };
  }

  Color get _statusColor {
    if (_lastError != null) return Colors.red;
    if (!_sessionReady) return Colors.orange;
    return switch (_trackingState) {
      ARTrackingState.tracking => Colors.green,
      ARTrackingState.paused => Colors.orange,
      ARTrackingState.stopped => Colors.red,
    };
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Scaffold(
      body: Stack(
        children: [
          // Full-screen AR view
          ARView(session: _session),

          // Status overlay (top)
          Positioned(
            top: MediaQuery.of(context).padding.top + 16,
            left: 16,
            right: 16,
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
              decoration: BoxDecoration(
                color: Colors.black54,
                borderRadius: BorderRadius.circular(12),
              ),
              child: Row(
                children: [
                  Container(
                    width: 10,
                    height: 10,
                    decoration: BoxDecoration(
                      color: _statusColor,
                      shape: BoxShape.circle,
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Text(
                      _statusText,
                      style: const TextStyle(color: Colors.white, fontSize: 14),
                    ),
                  ),
                  PopupMenuButton<_LayoutAction>(
                    tooltip: 'Room layout',
                    iconColor: Colors.white,
                    enabled:
                        _sessionReady &&
                        !_sceneCommandPending &&
                        !_modelLoading,
                    onSelected: _editLayout,
                    itemBuilder: (context) => [
                      const PopupMenuItem(
                        value: _LayoutAction.catalog,
                        child: Text('Catalog Models'),
                      ),
                      PopupMenuItem(
                        value: _LayoutAction.undo,
                        enabled: _canPlaceCube && _sceneState.canUndo,
                        child: const Text('Undo'),
                      ),
                      PopupMenuItem(
                        value: _LayoutAction.redo,
                        enabled: _canPlaceCube && _sceneState.canRedo,
                        child: const Text('Redo'),
                      ),
                      PopupMenuItem(
                        value: _LayoutAction.save,
                        enabled: !_sceneState.awaitingOrigin,
                        child: const Text('Save Layout'),
                      ),
                      PopupMenuItem(
                        value: _LayoutAction.restore,
                        enabled: _canPlaceCube,
                        child: const Text('Restore Layout'),
                      ),
                      const PopupMenuItem(
                        value: _LayoutAction.reset,
                        child: Text('Reset Layout'),
                      ),
                      const PopupMenuItem(
                        value: _LayoutAction.loadModel,
                        child: Text('Load Model from Link'),
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ),

          if (_placedObjects.isNotEmpty)
            Positioned(
              bottom: MediaQuery.of(context).padding.bottom + 80,
              left: 16,
              right: 16,
              child: Center(
                child: Material(
                  color: colors.surfaceContainerHighest,
                  borderRadius: BorderRadius.circular(12),
                  child: Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 8),
                    child: Wrap(
                      crossAxisAlignment: WrapCrossAlignment.center,
                      children: [
                        Text('Objects: ${_placedObjects.length}'),
                        TextButton(
                          onPressed: _sceneCommandPending
                              ? null
                              : () => _updateScene(() async {
                                  await _session.removeObject(
                                    _selectedId ?? _placedObjects.keys.last,
                                  );
                                }),
                          child: Text(
                            _selectedId == null
                                ? 'Remove Last'
                                : 'Delete Selected',
                          ),
                        ),
                        if (_selectedId != null)
                          TextButton(
                            onPressed:
                                _sceneCommandPending ||
                                    !_canPlaceCube ||
                                    _modelLoading
                                ? null
                                : () => _updateScene(() async {
                                    final armed = await _session
                                        .duplicateSelected();
                                    if (mounted && armed) {
                                      setState(
                                        () => _modelPrompt = _copyPrompt,
                                      );
                                    }
                                  }),
                            child: const Text('Duplicate'),
                          ),
                        TextButton(
                          onPressed: _sceneCommandPending
                              ? null
                              : () => _updateScene(() async {
                                  await _session.clearObjects();
                                }),
                          child: const Text('Clear All'),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ),

          // Keep the action in place when ARCore briefly loses tracking.
          Positioned(
            bottom: MediaQuery.of(context).padding.bottom + 16,
            left: 0,
            right: 0,
            child: Center(
              child: Wrap(
                spacing: 8,
                children: [
                  FloatingActionButton.extended(
                    heroTag: 'place-cube',
                    onPressed:
                        _canPlaceCube && !_modelLoading && !_sceneCommandPending
                        ? _placeCube
                        : null,
                    backgroundColor: _canPlaceCube
                        ? null
                        : colors.surfaceContainerHighest,
                    foregroundColor: _canPlaceCube
                        ? null
                        : colors.onSurfaceVariant,
                    icon: const Icon(Icons.add_box_rounded),
                    label: const Text('Place Cube'),
                  ),
                  FilledButton.icon(
                    onPressed:
                        _canPlaceCube && !_modelLoading && !_sceneCommandPending
                        ? () => _prepareModel()
                        : null,
                    icon: const Icon(Icons.chair_alt_outlined),
                    label: const Text('Place Chair'),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}
