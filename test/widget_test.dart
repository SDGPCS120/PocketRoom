import 'dart:ui' show Color;
import 'package:flutter_test/flutter_test.dart';

import 'package:cool_ar/cool_ar.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('ARSession can dispose after the native view is detached', () async {
    final session = ARSession();

    await expectLater(session.dispose(), completes);
  });

  group('Models & Serialization Tests', () {
    test('CubeConfig serialization to map', () {
      const config = CubeConfig(color: Color(0xFF4CAF50), size: 0.1);
      expect(config.size, 0.1);
      expect(config.color, const Color(0xFF4CAF50));

      final map = config.toMap();
      expect(map['size'], 0.1);
      expect(map['color'], isA<Map<String, dynamic>>());
      final colorMap = map['color'] as Map<String, dynamic>;
      expect(colorMap['a'], 1.0);
    });

    test('AREvent trackingStateChanged parsing', () {
      final event = AREvent.fromMap({
        'type': 'trackingStateChanged',
        'data': {'state': 'tracking'},
      });

      expect(event.type, AREventType.trackingStateChanged);
      expect(event.trackingState, ARTrackingState.tracking);
      expect(event.errorMessage, isNull);
    });

    test('transform events expose grounded position, yaw, and scale', () {
      final event = AREvent.fromMap({
        'type': 'objectTransformed',
        'data': {
          'id': 'chair',
          'position': {'x': 1, 'y': 0, 'z': -2.0},
          'yawRadians': 1.5,
          'scale': 0.75,
        },
      });

      expect(event.objectTransform, (
        id: 'chair',
        position: (x: 1.0, y: 0.0, z: -2.0),
        yawRadians: 1.5,
        scale: 0.75,
      ));
      expect(event.placedObject, isNull);
    });

    test('AREvent error parsing', () {
      final event = AREvent.fromMap({
        'type': 'error',
        'data': {'message': 'Camera not available'},
      });

      expect(event.type, AREventType.error);
      expect(event.errorMessage, 'Camera not available');
      expect(event.trackingState, isNull);
    });
  });
}
