import 'package:cool_ar_example/drive_model_folder.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('uses the shared folder ID and preserves its resource key', () {
    final folder = DriveModelFolder.fromLink(
      Uri.parse(
        'https://drive.google.com/drive/u/0/folders/Models_123?resourcekey=0-Key&usp=sharing',
      ),
    );
    expect(
      folder?.index.toString(),
      'https://drive.google.com/embeddedfolderview?id=Models_123&resourcekey=0-Key',
    );
    expect(
      DriveModelFolder.fromLink(
        Uri.parse('https://drive.google.com/file/d/Chair_123/view'),
      ),
      isNull,
    );
    expect(
      DriveModelFolder.fromLink(
        Uri.parse(
          'https://drive.google.com.example.org/drive/folders/Models_123',
        ),
      ),
      isNull,
    );
  });

  test('lists direct GLBs, preserves file sharing keys, and skips folders', () {
    final models = DriveModelFolder.parseListing('''
      <div id="flip-contents">
        <a href="https://drive.google.com/file/d/chair/view?resourcekey=0-Chair&amp;usp=drive_web">
          <div class="flip-entry-title">Chair &amp; Ottoman.GLB</div>
        </a>
        <a href="https://drive.google.com/file/d/chair/view"><div class="flip-entry-title">Chair.GLB</div></a>
        <a href="https://drive.google.com/file/d/desk/view"><div class="flip-entry-title">Desk.glb</div></a>
        <a href="https://drive.google.com/drive/folders/sub"><div class="flip-entry-title">Nested.glb</div></a>
        <a href="https://drive.google.com/file/d/old/view"><div class="flip-entry-title">Desk.gltf</div></a>
        <a href="https://other.example/file/d/not-google/view"><div class="flip-entry-title">Bad.glb</div></a>
      </div>
    ''');
    expect(models.map((file) => file.name), [
      'Chair & Ottoman.GLB',
      'Desk.glb',
    ]);
    expect(models.map((file) => file.displayName), ['Chair & Ottoman', 'Desk']);
    expect(models.map((file) => file.id), ['chair', 'desk']);
    expect(models.first.link.queryParameters['resourcekey'], '0-Chair');
  });

  test('distinguishes an empty folder from a sign-in page', () {
    expect(
      DriveModelFolder.parseListing('<div id="flip-contents"></div>'),
      isEmpty,
    );
    expect(
      () => DriveModelFolder.parseListing('<title>Sign in</title>'),
      throwsFormatException,
    );
  });
}
