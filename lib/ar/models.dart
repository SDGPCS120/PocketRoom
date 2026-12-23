import 'dart:ui' show Color;

/// Configuration for placing a cube in the AR scene.
///
/// Position is determined by the native hit-test at the user's tap location,
/// so Flutter only specifies visual properties.
class CubeConfig {
  /// Color of the cube.
  final Color color;

  /// Size of the cube in meters (uniform scale).
  final double size;

  const CubeConfig({this.color = const Color(0xFF4CAF50), this.size = 0.1});

  Map<String, dynamic> toMap() => {
    'color': {'r': color.r, 'g': color.g, 'b': color.b, 'a': color.a},
    'size': size,
  };
}

/// Types of events the native AR engine can emit.
enum AREventType {
  sessionReady,
  trackingStateChanged,
  objectPlaced,
  objectRemoved,
  objectsCleared,
  selectionChanged,
  objectTransformed,
  sceneChanged,
  error,
}

/// Tracking states reported by ARCore.
enum ARTrackingState { tracking, paused, stopped }

/// Grounded model dimensions in meters after uniform scaling.
typedef ARModelBounds = ({double width, double height, double depth});

/// A position in meters in the current AR session.
typedef ARPosition = ({double x, double y, double z});

/// A successfully placed object and its position at placement time.
typedef ARPlacedObject = ({String id, ARPosition position});

/// A committed transform for an object in the current session.
typedef ARObjectTransform = ({
  String id,
  ARPosition position,
  double yawRadians,
  double scale,
});

/// Availability of layout history and whether it needs a floor origin.
typedef ARSceneState = ({bool canUndo, bool canRedo, bool awaitingOrigin});

/// An event emitted from the native AR session via EventChannel.
class AREvent {
  final AREventType type;
  final Map<String, dynamic> data;

  const AREvent({required this.type, this.data = const {}});

  factory AREvent.fromMap(Map<dynamic, dynamic> map) {
    final typeStr = map['type'] as String;
    final data = Map<String, dynamic>.from(map['data'] as Map? ?? {});

    final type = switch (typeStr) {
      'sessionReady' => AREventType.sessionReady,
      'trackingStateChanged' => AREventType.trackingStateChanged,
      'objectPlaced' => AREventType.objectPlaced,
      'objectRemoved' => AREventType.objectRemoved,
      'objectsCleared' => AREventType.objectsCleared,
      'selectionChanged' => AREventType.selectionChanged,
      'objectTransformed' => AREventType.objectTransformed,
      'sceneChanged' => AREventType.sceneChanged,
      'error' => AREventType.error,
      _ => AREventType.error,
    };

    return AREvent(type: type, data: data);
  }

  /// Convenience getter for tracking state events.
  ARTrackingState? get trackingState {
    if (type != AREventType.trackingStateChanged) return null;
    return switch (data['state']) {
      'tracking' => ARTrackingState.tracking,
      'paused' => ARTrackingState.paused,
      'stopped' => ARTrackingState.stopped,
      _ => null,
    };
  }

  String? get objectId {
    if (type != AREventType.objectPlaced &&
        type != AREventType.objectRemoved &&
        type != AREventType.selectionChanged &&
        type != AREventType.objectTransformed) {
      return null;
    }
    final id = data['id'];
    return id is String && id.isNotEmpty ? id : null;
  }

  ARPlacedObject? get placedObject {
    if (type != AREventType.objectPlaced) return null;
    final id = objectId;
    final position = _position;
    if (id == null || position == null) return null;
    return (id: id, position: position);
  }

  ARObjectTransform? get objectTransform {
    if (type != AREventType.objectTransformed) return null;
    final id = objectId;
    final position = _position;
    final yaw = data['yawRadians'];
    final scale = data['scale'];
    if (id == null ||
        position == null ||
        yaw is! num ||
        scale is! num ||
        !yaw.isFinite ||
        !scale.isFinite ||
        scale <= 0) {
      return null;
    }
    return (
      id: id,
      position: position,
      yawRadians: yaw.toDouble(),
      scale: scale.toDouble(),
    );
  }

  ARPosition? get _position {
    final position = data['position'];
    if (position is! Map) return null;
    final x = position['x'];
    final y = position['y'];
    final z = position['z'];
    if (x is! num ||
        y is! num ||
        z is! num ||
        !x.isFinite ||
        !y.isFinite ||
        !z.isFinite) {
      return null;
    }
    return (x: x.toDouble(), y: y.toDouble(), z: z.toDouble());
  }

  ARSceneState? get sceneState {
    if (type != AREventType.sceneChanged) return null;
    final canUndo = data['canUndo'];
    final canRedo = data['canRedo'];
    final awaitingOrigin = data['awaitingOrigin'];
    if (canUndo is! bool || canRedo is! bool || awaitingOrigin is! bool) {
      return null;
    }
    return (canUndo: canUndo, canRedo: canRedo, awaitingOrigin: awaitingOrigin);
  }

  /// Convenience getter for error messages.
  String? get errorMessage =>
      type == AREventType.error ? data['message'] as String? : null;
}
