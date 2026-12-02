import 'dart:async';
import 'dart:collection';
import 'dart:convert';
import 'dart:io';
import 'dart:ui';

import 'package:flutter_inappwebview/flutter_inappwebview.dart';
import 'package:path_provider/path_provider.dart';
import 'package:share_plus/share_plus.dart';

const _maxBytes = 60 * 1024 * 1024;

UnmodifiableListView<UserScript> downloadScripts(String origin) =>
    UnmodifiableListView([
      UserScript(
        injectionTime: UserScriptInjectionTime.AT_DOCUMENT_START,
        forMainFrameOnly: true,
        source:
            '''
(() => {
  if (location.origin !== ${jsonEncode(origin)}) return;
  let busy = false;
  const notify = (...args) => window.flutter_inappwebview.callHandler('pluralisFile', ...args);
  const save = async (url, name) => {
    if (busy) return;
    const target = new URL(url, document.baseURI);
    if (target.origin !== location.origin) return;
    busy = true;
    let started = false;
    try {
      const response = await fetch(target.href, { credentials: 'same-origin' });
      if (!response.ok) throw new Error('download');
      const blob = await response.blob();
      if (!blob.size || blob.size > $_maxBytes) throw new Error('size');
      started = await notify('start', name || 'Arquivo', blob.type, blob.size);
      if (!started) throw new Error('start');
      for (let offset = 0; offset < blob.size; offset += 131072) {
        const bytes = new Uint8Array(await blob.slice(offset, offset + 131072).arrayBuffer());
        let binary = '';
        for (let i = 0; i < bytes.length; i += 4096) {
          binary += String.fromCharCode(...bytes.subarray(i, i + 4096));
        }
        if (!await notify('chunk', btoa(binary))) throw new Error('write');
      }
      await notify('finish');
    } catch (_) {
      if (started) await notify('abort');
      await notify('error');
    } finally {
      busy = false;
    }
  };

  window.pluralisSaveDownload = save;
  const intercept = anchor => {
    if (anchor instanceof HTMLAnchorElement && anchor.href.startsWith('blob:') &&
        (anchor.hasAttribute('download') || anchor.target === '_blank')) {
      void save(anchor.href, anchor.download || anchor.textContent.trim());
      return true;
    }
    return false;
  };

  // The web editor can generate an export link without adding it to the DOM.
  const click = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (!this.isConnected && intercept(this)) return;
    return click.call(this);
  };
  document.addEventListener('click', event => {
    if (intercept(event.target.closest?.('a'))) event.preventDefault();
  }, true);
})();
''',
      ),
    ]);

class WebDownload {
  WebDownload({required this.onError});
  final void Function(String) onError;

  RandomAccessFile? _writer;
  File? _file;
  Directory? _directory;
  String? _mime;
  int _expected = 0;
  int _written = 0;
  bool _busy = false;
  bool _disposed = false;

  Future<bool> receive(List<dynamic> args, Rect shareOrigin) async {
    if (args.isEmpty || _busy || _disposed) return false;
    _busy = true;
    try {
      switch (args.first) {
        case 'start':
          if (args.length != 4 ||
              args[1] is! String ||
              args[2] is! String ||
              args[3] is! num) {
            return false;
          }
          final size = (args[3] as num).toInt();
          if (size <= 0 || size > _maxBytes) return false;
          await _discard();
          final cache = await getTemporaryDirectory();
          _directory = await cache.createTemp('pluralis-export-');
          _mime = args[2] as String;
          _file = File(
            '${_directory!.path}/${_fileName(args[1] as String, _mime!)}',
          );
          _writer = await _file!.open(mode: FileMode.write);
          _expected = size;
          _written = 0;
          return true;
        case 'chunk':
          final writer = _writer;
          if (writer == null || args.length != 2 || args[1] is! String) {
            return false;
          }
          final chunk = args[1] as String;
          if (chunk.length > 180000) return false;
          final bytes = base64Decode(chunk);
          if (_written + bytes.length > _expected) return false;
          await writer.writeFrom(bytes);
          _written += bytes.length;
          return true;
        case 'finish':
          final writer = _writer;
          final file = _file;
          if (writer == null || file == null || _written != _expected) {
            await _discard();
            onError('Não foi possível salvar o arquivo completo.');
            return false;
          }
          _writer = null;
          await writer.close();
          await SharePlus.instance.share(
            ShareParams(
              files: [XFile(file.path, mimeType: _mime)],
              sharePositionOrigin: shareOrigin,
            ),
          );
          final directory = _directory;
          _directory = null;
          _file = null;
          // Leave time for the receiving app to read its shared file.
          if (directory != null) {
            Timer(
              const Duration(minutes: 10),
              () => unawaited(_remove(directory)),
            );
          }
          return true;
        case 'abort':
          await _discard();
          return true;
        case 'error':
          onError('Não foi possível abrir ou compartilhar o arquivo.');
          return true;
        default:
          return false;
      }
    } catch (_) {
      await _discard();
      onError('Não foi possível preparar o arquivo.');
      return false;
    } finally {
      _busy = false;
      if (_disposed) await _discard();
    }
  }

  String _fileName(String value, String mime) {
    var name = value.replaceAll(RegExp(r'[^a-zA-Z0-9À-ÿ ._-]'), '_').trim();
    name = name.replaceFirst(RegExp(r'^\.+'), '');
    if (name.isEmpty) name = 'Arquivo';
    if (name.length > 120) name = name.substring(0, 120);
    if (!RegExp(r'\.[a-zA-Z0-9]{1,8}$').hasMatch(name)) {
      final extension = switch (mime.split(';').first) {
        'application/pdf' => '.pdf',
        'application/vnd.openxmlformats-officedocument.wordprocessingml.document' =>
          '.docx',
        'image/jpeg' => '.jpg',
        'image/png' => '.png',
        'text/plain' => '.txt',
        _ => '',
      };
      name += extension;
    }
    return name;
  }

  Future<void> _discard() async {
    final writer = _writer;
    final directory = _directory;
    _writer = null;
    _directory = null;
    _file = null;
    if (writer != null) await writer.close();
    if (directory != null) await _remove(directory);
  }

  Future<void> _remove(Directory directory) async {
    try {
      await directory.delete(recursive: true);
    } on FileSystemException {
      // The operating system can clear its temporary cache independently.
    }
  }

  void dispose() {
    _disposed = true;
    if (!_busy) unawaited(_discard());
  }
}
