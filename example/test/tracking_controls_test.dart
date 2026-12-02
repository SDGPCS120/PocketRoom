import 'package:cool_ar_example/main.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets(
    'Place Cube stays visible while tracking pauses and recovers',
    (tester) async {
      const events = 'cool_ar/ar/events';
      final messenger = tester.binding.defaultBinaryMessenger;
      messenger.setMockMethodCallHandler(const MethodChannel(events), (
        _,
      ) async {
        return null;
      });

      Future<void> emit(
        String type, [
        Map<String, String> data = const {},
      ]) async {
        await messenger.handlePlatformMessage(
          events,
          const StandardMethodCodec().encodeSuccessEnvelope({
            'type': type,
            'data': data,
          }),
          (_) {},
        );
        await tester.pump();
      }

      final buttonFinder = find.widgetWithText(
        FloatingActionButton,
        'Place Cube',
      );
      FloatingActionButton button() => tester.widget(buttonFinder);

      await tester.pumpWidget(const CoolARApp());
      await tester.pump();
      await emit('sessionReady');
      final location = tester.getCenter(buttonFinder);
      expect(button().onPressed, isNull);

      await emit('trackingStateChanged', {'state': 'tracking'});
      await tester.pump(const Duration(milliseconds: 150));
      await emit('trackingStateChanged', {'state': 'paused'});
      await tester.pump(const Duration(milliseconds: 400));
      expect(button().onPressed, isNull);
      expect(tester.getCenter(buttonFinder), location);

      await emit('trackingStateChanged', {'state': 'tracking'});
      await tester.pump(const Duration(milliseconds: 400));
      expect(button().onPressed, isNotNull);

      await emit('trackingStateChanged', {'state': 'paused'});
      expect(button().onPressed, isNull);
      expect(tester.getCenter(buttonFinder), location);

      await tester.pumpWidget(const SizedBox.shrink());
      await tester.pump();
    },
    variant: const TargetPlatformVariant({TargetPlatform.iOS}),
  );
}
