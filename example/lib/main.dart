import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'package:cool_ar/cool_ar.dart';

void main() {
  runApp(const CoolARApp());
}

class CoolARApp extends StatelessWidget {
  const CoolARApp({super.key});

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
      home: const ARDemoScreen(),
    );
  }
}

class ARDemoScreen extends StatefulWidget {
  const ARDemoScreen({super.key});

  @override
  State<ARDemoScreen> createState() => _ARDemoScreenState();
}

class _ARDemoScreenState extends State<ARDemoScreen> {
  static const _trackingRecoveryDelay = Duration(milliseconds: 400);
  final _session = ARSession();
  Timer? _trackingRecovery;

  bool get _canPlaceCube =>
      _sessionReady && _trackingState == ARTrackingState.tracking;

  bool _sessionReady = false;
  ARTrackingState _trackingState = ARTrackingState.paused;
  String? _lastError;
  final _placedObjects = <String, ARPlacedObject>{};
  bool _sceneCommandPending = false;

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
        setState(() => _placedObjects[object.id] = object);
      case AREventType.objectRemoved:
        setState(() => _placedObjects.remove(event.objectId));
      case AREventType.objectsCleared:
        setState(_placedObjects.clear);
      case AREventType.error:
        setState(() => _lastError = event.errorMessage);
    }
  }

  Future<void> _placeCube() async {
    if (!_canPlaceCube) return;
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

  Future<void> _updateScene(Future<void> Function() command) async {
    if (_sceneCommandPending) return;
    setState(() => _sceneCommandPending = true);
    try {
      await command();
    } on PlatformException catch (error) {
      if (mounted) setState(() => _lastError = error.message);
    } finally {
      if (mounted) setState(() => _sceneCommandPending = false);
    }
  }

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
      ARTrackingState.tracking => 'Tap on a surface to place a cube',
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
                        Text('Cubes: ${_placedObjects.length}'),
                        TextButton(
                          onPressed: _sceneCommandPending
                              ? null
                              : () => _updateScene(() async {
                                  await _session.removeObject(
                                    _placedObjects.keys.last,
                                  );
                                }),
                          child: const Text('Remove Last'),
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
              child: FloatingActionButton.extended(
                onPressed: _canPlaceCube ? _placeCube : null,
                backgroundColor: _canPlaceCube
                    ? null
                    : colors.surfaceContainerHighest,
                foregroundColor: _canPlaceCube ? null : colors.onSurfaceVariant,
                icon: const Icon(Icons.add_box_rounded),
                label: const Text('Place Cube'),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
