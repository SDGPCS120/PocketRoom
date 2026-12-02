import 'package:cool_ar_example/main.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets(
    'Place Cube stays visible while tracking pauses and recovers',
    (tester) async {
      mockEvents(tester);

      final buttonFinder = find.widgetWithText(
        FloatingActionButton,
        'Place Cube',
      );
      FloatingActionButton button() => tester.widget(buttonFinder);

      await tester.pumpWidget(const CoolARApp());
      await tester.pump();
      await emit(tester, 'sessionReady');
      final location = tester.getCenter(buttonFinder);
      expect(button().onPressed, isNull);

      await emit(tester, 'trackingStateChanged', {'state': 'tracking'});
      await tester.pump(const Duration(milliseconds: 150));
      await emit(tester, 'trackingStateChanged', {'state': 'paused'});
      await tester.pump(const Duration(milliseconds: 400));
      expect(button().onPressed, isNull);
      expect(tester.getCenter(buttonFinder), location);

      await emit(tester, 'trackingStateChanged', {'state': 'tracking'});
      await tester.pump(const Duration(milliseconds: 400));
      expect(button().onPressed, isNotNull);

      await emit(tester, 'trackingStateChanged', {'state': 'paused'});
      expect(button().onPressed, isNull);
      expect(tester.getCenter(buttonFinder), location);

      await tester.pumpWidget(const SizedBox.shrink());
      await tester.pump();
    },
    variant: const TargetPlatformVariant({TargetPlatform.iOS}),
  );

  testWidgets(
    'Cube list follows native placements, removal, and clear events',
    (tester) async {
      mockEvents(tester);
      const commands = MethodChannel('cool_ar/ar/session');
      final messenger = tester.binding.defaultBinaryMessenger;
      final calls = <MethodCall>[];
      messenger.setMockMethodCallHandler(commands, (call) async {
        calls.add(call);
        return switch (call.method) {
          'removeObject' => true,
          'clearObjects' => 1,
          _ => null,
        };
      });

      await tester.pumpWidget(const CoolARApp());
      await tester.pump();
      await emit(tester, 'sessionReady');
      await emit(tester, 'trackingStateChanged', {'state': 'tracking'});
      await tester.pump(const Duration(milliseconds: 400));

      await tester.tap(find.text('Place Cube'));
      await tester.pump();
      expect(calls.single.method, 'placeObject');
      expect(find.textContaining('Cubes:'), findsNothing);

      for (final id in ['first', 'second']) {
        await emit(tester, 'objectPlaced', {
          'id': id,
          'position': {'x': 0.0, 'y': 0.0, 'z': -1.0},
        });
      }
      expect(find.text('Cubes: 2'), findsOneWidget);

      await tester.tap(find.text('Remove Last'));
      await tester.pump();
      expect(calls.last.method, 'removeObject');
      expect(calls.last.arguments, {'id': 'second'});
      expect(find.text('Cubes: 2'), findsOneWidget);
      await emit(tester, 'objectRemoved', {'id': 'second'});
      expect(find.text('Cubes: 1'), findsOneWidget);

      await tester.tap(find.text('Clear All'));
      await tester.pump();
      expect(calls.last.method, 'clearObjects');
      await emit(tester, 'objectsCleared');
      expect(find.textContaining('Cubes:'), findsNothing);

      await tester.pumpWidget(const SizedBox.shrink());
      await tester.pump();
    },
    variant: const TargetPlatformVariant({TargetPlatform.iOS}),
  );
}

const _events = 'cool_ar/ar/events';

void mockEvents(WidgetTester tester) {
  tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
    const MethodChannel(_events),
    (_) async => null,
  );
}

Future<void> emit(
  WidgetTester tester,
  String type, [
  Map<String, Object> data = const {},
]) async {
  await tester.binding.defaultBinaryMessenger.handlePlatformMessage(
    _events,
    const StandardMethodCodec().encodeSuccessEnvelope({
      'type': type,
      'data': data,
    }),
    (_) {},
  );
  await tester.pump();
}
