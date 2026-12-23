import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:html/parser.dart' as html;

typedef DriveModelFile = ({String id, String name, Uri link});

extension DriveModelFileDisplay on DriveModelFile {
  String get displayName => name.substring(0, name.length - 4);
}

class DriveModelFolder {
  const DriveModelFolder._(this.index);

  final Uri index;
  static final _folderPath = RegExp(
    r'^/drive/(?:u/[0-9]+/)?folders/([A-Za-z0-9_-]+)/?$',
  );
  static final _filePath = RegExp(
    r'^/file/d/([A-Za-z0-9_-]+)(?:/(?:view|preview|edit))?/?$',
  );
  static final _token = RegExp(r'^[A-Za-z0-9_-]+$');
  static const _timeout = Duration(seconds: 10);
  static const _maxIndexBytes = 1024 * 1024;

  static DriveModelFolder? fromLink(Uri uri) {
    if (!_isDriveUrl(uri)) return null;
    final id = _folderPath.firstMatch(uri.path)?.group(1);
    if (id == null) return null;
    final key = uri.queryParameters['resourcekey'];
    if (key != null && !_token.hasMatch(key)) {
      throw const FormatException(
        'The Google Drive folder link has an invalid resource key.',
      );
    }
    return DriveModelFolder._(
      Uri.https('drive.google.com', '/embeddedfolderview', {
        'id': id,
        'resourcekey': ?key,
      }),
    );
  }

  Future<List<DriveModelFile>> list() async {
    final client = HttpClient()..connectionTimeout = _timeout;
    try {
      return await _read(client).timeout(_timeout);
    } finally {
      client.close(force: true);
    }
  }

  Future<List<DriveModelFile>> _read(HttpClient client) async {
    final request = await client.getUrl(index);
    request.followRedirects = false;
    final response = await request.close();
    if (response.statusCode != HttpStatus.ok) {
      throw const FormatException(
        'Could not open the Drive folder. Check that anyone with the link can view it.',
      );
    }
    final body = BytesBuilder(copy: false);
    await for (final chunk in response) {
      if (body.length + chunk.length > _maxIndexBytes) {
        throw const FormatException(
          'This Drive folder has too many entries to list.',
        );
      }
      body.add(chunk);
    }
    return parseListing(utf8.decode(body.takeBytes()));
  }

  static List<DriveModelFile> parseListing(String listing) {
    final page = html.parse(listing);
    if (page.querySelector('#flip-contents') == null) {
      throw const FormatException(
        'Drive did not return a folder listing. Check the folder sharing settings.',
      );
    }
    final files = <String, DriveModelFile>{};
    for (final entry in page.querySelectorAll('#flip-contents a[href]')) {
      final name = entry.querySelector('.flip-entry-title')?.text.trim();
      if (name == null ||
          name.length <= 4 ||
          !name.toLowerCase().endsWith('.glb')) {
        continue;
      }
      final link = Uri.tryParse(entry.attributes['href'] ?? '');
      if (link == null || !_isDriveUrl(link)) continue;
      final id =
          _filePath.firstMatch(link.path)?.group(1) ??
          (link.path == '/open' ? link.queryParameters['id'] : null);
      if (id == null || !_token.hasMatch(id)) continue;
      files.putIfAbsent(id, () => (id: id, name: name, link: link));
    }
    return files.values.toList()
      ..sort((a, b) => a.name.toLowerCase().compareTo(b.name.toLowerCase()));
  }

  static bool _isDriveUrl(Uri uri) =>
      uri.scheme == 'https' &&
      uri.host == 'drive.google.com' &&
      uri.port == 443 &&
      uri.userInfo.isEmpty;
}
