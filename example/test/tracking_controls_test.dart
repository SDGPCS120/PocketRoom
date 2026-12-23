import 'package:cool_ar_example/ar_model_catalog.dart';
import 'package:cool_ar_example/main.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets(
    'Catalog selection prepares the model URL and width',
    (tester) async {
      mockEvents(tester);
      final catalog = _TestCatalog();
      final calls = <MethodCall>[];
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        const MethodChannel('cool_ar/ar/session'),
        (call) async {
          calls.add(call);
          return call.method == 'prepareModel'
              ? {'width': 0.72, 'height': 0.8, 'depth': 0.6}
              : null;
        },
      );

      await tester.pumpWidget(CoolARApp(catalog: catalog));
      await tester.pump();
      await emit(tester, 'sessionReady');
      await tester.pumpAndSettle();
      await tester.tap(find.byTooltip('Room layout'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Catalog Models'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Load More'));
      await tester.pumpAndSettle();
      expect(catalog.requests, [null, 'first-page']);
      expect(find.text('72 W × 80 H × 60 L cm'), findsOneWidget);
      await tester.tap(find.text('Lounge Chair'));
      await tester.pumpAndSettle();

      expect(calls.single.method, 'prepareModel');
      expect(calls.single.arguments, {
        'url': _TestCatalog.link,
        'targetWidthMeters': 0.72,
      });
      await emit(tester, 'trackingStateChanged', {'state': 'tracking'});
      await tester.pump(const Duration(milliseconds: 400));
      expect(
        find.text('Lounge Chair ready (72 cm wide). Tap the floor.'),
        findsOneWidget,
      );
      expect(find.textContaining('Objects:'), findsNothing);
      await tester.pumpWidget(const SizedBox.shrink());
      await tester.pump();
    },
    variant: const TargetPlatformVariant({TargetPlatform.iOS}),
  );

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
    'Room layout uses native history and shows the restore origin prompt',
    (tester) async {
      mockEvents(tester);
      const commands = MethodChannel('cool_ar/ar/session');
      final calls = <String>[];
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(commands, (
        call,
      ) async {
        calls.add(call.method);
        return switch (call.method) {
          'undoScene' => true,
          'restoreSavedScene' => {'awaitingOrigin': true},
          _ => null,
        };
      });

      await tester.pumpWidget(const CoolARApp());
      await tester.pump();
      await emit(tester, 'sessionReady');
      await emit(tester, 'trackingStateChanged', {'state': 'tracking'});
      await tester.pump(const Duration(milliseconds: 400));
      await emit(tester, 'sceneChanged', {
        'canUndo': true,
        'canRedo': false,
        'awaitingOrigin': false,
      });
      await tester.pumpAndSettle();

      Future<void> choose(String option) async {
        await tester.tap(find.byTooltip('Room layout'));
        await tester.pumpAndSettle();
        await tester.tap(find.text(option));
        await tester.pumpAndSettle();
      }

      await choose('Undo');
      await choose('Restore Layout');
      await emit(tester, 'sceneChanged', {
        'canUndo': false,
        'canRedo': true,
        'awaitingOrigin': true,
      });
      await tester.pumpAndSettle();
      expect(calls, ['undoScene', 'restoreSavedScene']);
      expect(
        find.text('Tap the floor to place the saved layout.'),
        findsOneWidget,
      );

      await choose('Reset Layout');
      expect(calls.last, 'resetScene');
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
          'prepareModel' => {'width': .5, 'height': .95, 'depth': .51},
          'duplicateSelected' => true,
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

      await tester.tap(find.text('Place Chair'));
      await tester.pump();
      expect(calls.single.method, 'prepareModel');
      expect(calls.single.arguments, {'targetWidthMeters': .5});
      expect(find.textContaining('Chair ready (50 cm wide)'), findsOneWidget);
      expect(find.textContaining('Objects:'), findsNothing);

      await tester.tap(find.text('Place Cube'));
      await tester.pump();
      expect(calls.last.method, 'placeObject');
      expect(find.textContaining('Objects:'), findsNothing);

      for (final id in ['first', 'second']) {
        await emit(tester, 'objectPlaced', {
          'id': id,
          'position': {'x': 0.0, 'y': 0.0, 'z': -1.0},
        });
      }
      expect(find.text('Objects: 2'), findsOneWidget);

      await emit(tester, 'selectionChanged', {'id': 'first'});
      await tester.pumpAndSettle();
      await tester.tap(find.text('Duplicate'));
      await tester.pump();
      expect(calls.last.method, 'duplicateSelected');
      expect(find.text('Copy ready. Tap the floor.'), findsOneWidget);
      expect(find.text('Objects: 2'), findsOneWidget);

      await tester.tap(find.text('Delete Selected'));
      await tester.pump();
      expect(calls.last.method, 'removeObject');
      expect(calls.last.arguments, {'id': 'first'});
      expect(find.text('Objects: 2'), findsOneWidget);
      await emit(tester, 'selectionChanged');
      await emit(tester, 'objectRemoved', {'id': 'first'});
      expect(find.text('Objects: 1'), findsOneWidget);
      expect(find.text('Copy ready. Tap the floor.'), findsNothing);

      await tester.tap(find.text('Clear All'));
      await tester.pump();
      expect(calls.last.method, 'clearObjects');
      await emit(tester, 'objectsCleared');
      expect(find.textContaining('Objects:'), findsNothing);

      await tester.pumpWidget(const SizedBox.shrink());
      await tester.pump();
    },
    variant: const TargetPlatformVariant({TargetPlatform.iOS}),
  );
}

class _TestCatalog implements ArModelCatalog {
  static const link = 'https://drive.google.com/file/d/example_123/view';
  final requests = <String?>[];

  @override
  Future<CatalogPage> page({String? after}) async {
    requests.add(after);
    if (after == null) {
      return (models: <CatalogModel>[], nextCursor: 'first-page');
    }
    return HttpArModelCatalog.decodePage('''
      {"success":true,"data":{"nextCursor":null,"models":[
        {"id":"chair","name":"Lounge Chair","modelUrl":"$link","targetWidthMeters":0.72,
         "dimensionsMeters":{"width":0.72,"height":0.8,"length":0.6}}
      ]}}
    ''');
  }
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
