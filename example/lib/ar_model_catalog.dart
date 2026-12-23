import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:flutter/foundation.dart';

import 'drive_model_folder.dart';

const ArModelCatalog defaultArModelCatalog =
    bool.hasEnvironment('POCKETROOM_AR_CATALOG_URL')
    ? HttpArModelCatalog(String.fromEnvironment('POCKETROOM_AR_CATALOG_URL'))
    : DriveArModelCatalog(
        String.fromEnvironment(
          'POCKETROOM_DRIVE_MODELS_URL',
          defaultValue:
              'https://drive.google.com/drive/folders/1b11aVM4zrCxMYKq7hqNuMQLDGnjrU_eY',
        ),
      );

typedef CatalogModel = ({
  String id,
  String name,
  Uri source,
  double targetWidthMeters,
  CatalogDimensions? dimensionsMeters,
});

typedef CatalogDimensions = ({double width, double height, double length});

typedef CatalogPage = ({List<CatalogModel> models, String? nextCursor});

abstract interface class ArModelCatalog {
  Future<CatalogPage> page({String? after});
}

class DriveArModelCatalog implements ArModelCatalog {
  const DriveArModelCatalog(this.folderUrl);

  final String folderUrl;

  @override
  Future<CatalogPage> page({String? after}) async {
    final uri = Uri.tryParse(folderUrl.trim());
    final folder = uri == null ? null : DriveModelFolder.fromLink(uri);
    if (folder == null) {
      throw const FormatException(
        'Configure a shared Google Drive Models folder.',
      );
    }
    final files = await folder.list();
    return (
      models: [
        for (final file in files)
          (
            id: file.id,
            name: file.displayName,
            source: file.link,
            targetWidthMeters: 0.5,
            dimensionsMeters: null,
          ),
      ],
      nextCursor: null,
    );
  }
}

class HttpArModelCatalog implements ArModelCatalog {
  const HttpArModelCatalog(this.url);

  final String url;
  static const _timeout = Duration(seconds: 10);
  static const _maxBytes = 1024 * 1024;

  @override
  Future<CatalogPage> page({String? after}) async {
    final local = Uri.tryParse(url.trim());
    final isUsbCatalog =
        !kReleaseMode &&
        local?.scheme == 'http' &&
        local?.host == '127.0.0.1' &&
        local?.userInfo.isEmpty == true;
    final endpoint = isUsbCatalog ? local : _httpsUrl(url);
    if (endpoint == null) {
      throw const FormatException(
        'Configure POCKETROOM_AR_CATALOG_URL with the HTTPS catalog endpoint.',
      );
    }
    final target = endpoint.replace(
      queryParameters: {...endpoint.queryParameters, 'after': ?after},
    );
    final client = HttpClient()..connectionTimeout = _timeout;
    try {
      return await _read(client, target).timeout(_timeout);
    } finally {
      client.close(force: true);
    }
  }

  Future<CatalogPage> _read(HttpClient client, Uri target) async {
    final request = await client.getUrl(target);
    request.followRedirects = false;
    request.headers.set(HttpHeaders.acceptHeader, 'application/json');
    final response = await request.close();
    if (response.statusCode != HttpStatus.ok) {
      throw HttpException(
        'Model catalog returned HTTP ${response.statusCode}.',
      );
    }
    final body = BytesBuilder(copy: false);
    await for (final chunk in response) {
      if (body.length + chunk.length > _maxBytes) {
        throw const FormatException('Model catalog response is too large.');
      }
      body.add(chunk);
    }
    return decodePage(utf8.decode(body.takeBytes()));
  }

  static CatalogPage decodePage(String json) {
    final response = jsonDecode(json);
    if (response is! Map ||
        response['success'] != true ||
        response['data'] is! Map) {
      throw const FormatException('Invalid model catalog response.');
    }
    final data = response['data'] as Map;
    final entries = data['models'];
    final next = data['nextCursor'];
    if (entries is! List ||
        (next != null && (next is! String || next.isEmpty))) {
      throw const FormatException('Invalid model catalog page.');
    }
    final models = entries.map(_decodeModel).toList(growable: false);
    return (models: models, nextCursor: next as String?);
  }

  static CatalogModel _decodeModel(Object? value) {
    if (value is Map) {
      final id = value['id'];
      final name = value['name'];
      final rawUrl = value['modelUrl'];
      final source = rawUrl is String ? _httpsUrl(rawUrl) : null;
      final width = value['targetWidthMeters'];
      if (id is String &&
          id.isNotEmpty &&
          name is String &&
          name.isNotEmpty &&
          source != null &&
          width is num &&
          width >= 0.01 &&
          width <= 20) {
        return (
          id: id,
          name: name,
          source: source,
          targetWidthMeters: width.toDouble(),
          dimensionsMeters: _decodeDimensions(value['dimensionsMeters']),
        );
      }
    }
    throw const FormatException('Invalid model metadata in the catalog.');
  }

  static CatalogDimensions? _decodeDimensions(Object? value) {
    if (value == null) return null;
    if (value is Map) {
      final width = value['width'];
      final height = value['height'];
      final length = value['length'];
      if (width is num &&
          width.isFinite &&
          width > 0 &&
          height is num &&
          height.isFinite &&
          height > 0 &&
          length is num &&
          length.isFinite &&
          length > 0) {
        return (
          width: width.toDouble(),
          height: height.toDouble(),
          length: length.toDouble(),
        );
      }
    }
    throw const FormatException('Invalid model dimensions in the catalog.');
  }

  static Uri? _httpsUrl(String value) {
    final uri = Uri.tryParse(value.trim());
    return uri != null &&
            uri.scheme == 'https' &&
            uri.host.isNotEmpty &&
            uri.userInfo.isEmpty
        ? uri
        : null;
  }
}
