import 'dart:async';

import 'package:flutter/services.dart';

import 'models.dart';

/// Communicates with the native AR engine via Platform Channels.
///
/// This class is platform-agnostic — it talks through channel names only.
/// The native side (Android/iOS) implements the actual AR logic.
///
/// There is no `initialize()` method. The AR session starts automatically
/// when the native [ARView] is created. Session readiness is communicated
/// back via the [events] stream as an [AREventType.sessionReady] event.
class ARSession {
  static const _methodChannel = MethodChannel('cool_ar/ar/session');
  static const _eventChannel = EventChannel('cool_ar/ar/events');

  StreamSubscription<dynamic>? _eventSubscription;
  final _eventController = StreamController<AREvent>.broadcast();

  bool _isListening = false;

  /// Stream of events from the native AR engine.
  ///
  /// Events include:
  /// - [AREventType.sessionReady] — AR session is initialized
  /// - [AREventType.trackingStateChanged] — tracking / paused / stopped
  /// - [AREventType.error] — error with message
  Stream<AREvent> get events => _eventController.stream;

  /// Start listening to the native EventChannel.
  ///
  /// Called automatically by [ARView] when the native view is created.
  /// Safe to call multiple times — only subscribes once.
  void startListening() {
    if (_isListening) return;
    _isListening = true;

    _eventSubscription = _eventChannel.receiveBroadcastStream().listen(
      (dynamic event) {
        if (event is Map) {
          _eventController.add(AREvent.fromMap(event));
        }
      },
      onError: (dynamic error) {
        _eventController.add(
          AREvent(type: AREventType.error, data: {'message': error.toString()}),
        );
      },
    );
  }

  /// Set the cube configuration for the next successful surface tap.
  ///
  /// The native side performs a hit-test against detected planes
  /// and emits [AREventType.objectPlaced] after placement succeeds.
  Future<void> placeObject(CubeConfig config) async {
    await _methodChannel.invokeMethod('placeObject', config.toMap());
  }

  /// Decode a self-contained GLB from HTTPS or a Google Drive file link.
  /// Arms the model for the next floor tap.
  /// Omitting [source] prepares the bundled sample chair.
  Future<ARModelBounds> prepareModel({
    Uri? source,
    required double targetWidthMeters,
  }) async {
    if (source != null && (source.scheme != 'https' || source.host.isEmpty)) {
      throw ArgumentError.value(source, 'source', 'Expected an HTTPS URL');
    }
    if (!targetWidthMeters.isFinite ||
        targetWidthMeters < 0.01 ||
        targetWidthMeters > 20) {
      throw ArgumentError.value(
        targetWidthMeters,
        'targetWidthMeters',
        'Expected 0.01 to 20 meters',
      );
    }
    final data = await _methodChannel
        .invokeMapMethod<String, num>('prepareModel', {
          if (source != null) 'url': source.toString(),
          'targetWidthMeters': targetWidthMeters,
        });
    final width = data?['width']?.toDouble();
    final height = data?['height']?.toDouble();
    final depth = data?['depth']?.toDouble();
    if (width == null ||
        height == null ||
        depth == null ||
        !width.isFinite ||
        !height.isFinite ||
        !depth.isFinite ||
        width <= 0 ||
        height <= 0 ||
        depth <= 0) {
      throw StateError('The engine returned invalid model dimensions.');
    }
    return (width: width, height: height, depth: depth);
  }

  /// Arm a copy of the selected object for the next valid floor tap.
  /// Returns false when the native scene has no selection.
  Future<bool> duplicateSelected() async =>
      await _methodChannel.invokeMethod<bool>('duplicateSelected') ?? false;

  /// Remove an object by its session-scoped ID. Returns false if absent.
  Future<bool> removeObject(String id) async =>
      await _methodChannel.invokeMethod<bool>('removeObject', {'id': id}) ??
      false;

  /// Remove all objects from this session and return the number removed.
  Future<int> clearObjects() async =>
      await _methodChannel.invokeMethod<int>('clearObjects') ?? 0;

  /// Export the committed room-relative layout as versioned JSON.
  Future<String> exportScene() async =>
      (await _methodChannel.invokeMethod<String>('exportScene'))!;

  /// Write the committed layout to the app's local saved slot.
  Future<void> saveScene() => _methodChannel.invokeMethod<void>('saveScene');

  /// Restore a versioned layout. A true result means it awaits a floor tap.
  Future<bool> restoreScene(String json) =>
      _restore('restoreScene', {'json': json});

  /// Restore the locally saved layout. A true result means it awaits a floor tap.
  Future<bool> restoreSavedScene() => _restore('restoreSavedScene');

  /// Apply the previous committed edit, if any.
  Future<bool> undoScene() async =>
      await _methodChannel.invokeMethod<bool>('undoScene') ?? false;

  /// Reapply the next committed edit, if any.
  Future<bool> redoScene() async =>
      await _methodChannel.invokeMethod<bool>('redoScene') ?? false;

  /// Clear the layout. The operation can be undone during this session.
  Future<void> resetScene() => _methodChannel.invokeMethod<void>('resetScene');

  Future<bool> _restore(String method, [Map<String, Object>? arguments]) async {
    final response = await _methodChannel.invokeMapMethod<String, bool>(
      method,
      arguments,
    );
    return response?['awaitingOrigin'] ?? false;
  }

  /// Clean up resources.
  ///
  /// Called automatically by [ARView] when the widget is disposed.
  Future<void> dispose() async {
    await _eventSubscription?.cancel();
    _eventSubscription = null;
    _isListening = false;
    await _eventController.close();
    try {
      await _methodChannel.invokeMethod<void>('dispose');
    } on MissingPluginException {
      // The native view may already have released the session and its handler.
    }
  }
}
