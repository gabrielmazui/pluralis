import 'dart:convert';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_inappwebview/flutter_inappwebview.dart';
import 'package:permission_handler/permission_handler.dart';
import 'package:url_launcher/url_launcher.dart';

import 'web_download.dart';

const serverUrl = String.fromEnvironment(
  'PLURALIS_URL',
  defaultValue: 'https://pluralis.page',
);

void main() => runApp(const PluralisApp());

class PluralisApp extends StatelessWidget {
  const PluralisApp({super.key, this.url = serverUrl});
  final String url;

  @override
  Widget build(BuildContext context) {
    final server = Uri.tryParse(url);
    final valid =
        server != null &&
        server.scheme == 'https' &&
        server.host.isNotEmpty &&
        server.userInfo.isEmpty;
    return MaterialApp(
      title: 'Pluralis',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(colorSchemeSeed: const Color(0xff6946a0)),
      home: valid
          ? PortalScreen(server: server)
          : const Scaffold(
              body: Center(child: Text('Endereço do Pluralis inválido.')),
            ),
    );
  }
}

class PortalScreen extends StatefulWidget {
  const PortalScreen({super.key, required this.server});
  final Uri server;

  @override
  State<PortalScreen> createState() => _PortalScreenState();
}

class _PortalScreenState extends State<PortalScreen> {
  InAppWebViewController? _web;
  late final _downloads = WebDownload(onError: _notify);
  double _progress = 0;
  bool _failed = false;
  bool _goingBack = false;

  bool _trusted(Uri? url) =>
      url != null &&
      url.scheme == 'https' &&
      url.userInfo.isEmpty &&
      url.origin == widget.server.origin;

  void _notify(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> _openExternal(Uri url) async {
    if (!const {'https', 'mailto', 'tel'}.contains(url.scheme)) return;
    try {
      if (await launchUrl(url, mode: LaunchMode.externalApplication)) return;
    } catch (_) {
      // Keep the current page available when there is no external handler.
    }
    _notify('Não foi possível abrir este link.');
  }

  Future<void> _back() async {
    if (_goingBack) return;
    _goingBack = true;
    try {
      final web = _web;
      if (web != null && await web.canGoBack()) {
        await web.goBack();
      } else if (Platform.isAndroid) {
        await SystemNavigator.pop();
      }
    } finally {
      _goingBack = false;
    }
  }

  Future<PermissionResponse> _permission(PermissionRequest request) async {
    final microphone = PermissionResourceType.MICROPHONE;
    final camera = PermissionResourceType.CAMERA;
    final both = PermissionResourceType.CAMERA_AND_MICROPHONE;
    final resources = request.resources;
    final trusted =
        _trusted(request.origin) &&
        resources.isNotEmpty &&
        resources.every(
          (resource) => {microphone, camera, both}.contains(resource),
        );
    if (!trusted) {
      return PermissionResponse(action: PermissionResponseAction.DENY);
    }

    if (Platform.isIOS) {
      return PermissionResponse(
        resources: resources,
        action: PermissionResponseAction.PROMPT,
      );
    }
    final needed = [
      if (resources.contains(camera) || resources.contains(both))
        Permission.camera,
      if (resources.contains(microphone) || resources.contains(both))
        Permission.microphone,
    ];
    final statuses = await needed.request();
    final allowed =
        statuses.length == needed.length &&
        statuses.values.every((status) => status.isGranted);
    return PermissionResponse(
      resources: resources,
      action: allowed
          ? PermissionResponseAction.GRANT
          : PermissionResponseAction.DENY,
    );
  }

  void _retry() {
    setState(() {
      _failed = false;
      _progress = 0;
    });
    _web?.reload();
  }

  @override
  void dispose() {
    _downloads.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) _back();
      },
      child: Scaffold(
        body: SafeArea(
          child: Stack(
            children: [
              InAppWebView(
                initialUrlRequest: URLRequest(
                  url: WebUri(widget.server.toString()),
                ),
                initialSettings: InAppWebViewSettings(
                  useShouldOverrideUrlLoading: true,
                  useOnDownloadStart: true,
                  allowsInlineMediaPlayback: true,
                  supportMultipleWindows: true,
                  javaScriptCanOpenWindowsAutomatically: false,
                  javaScriptBridgeForMainFrameOnly: true,
                  javaScriptBridgeOriginAllowList: {
                    Platform.isAndroid
                        ? widget.server.origin
                        : '^${RegExp.escape(widget.server.origin)}\$',
                  },
                  allowFileAccessFromFileURLs: false,
                  allowUniversalAccessFromFileURLs: false,
                ),
                initialUserScripts: downloadScripts(widget.server.origin),
                onWebViewCreated: (controller) {
                  _web = controller;
                  controller.addJavaScriptHandler(
                    handlerName: 'pluralisFile',
                    callback: (JavaScriptHandlerFunctionData data) {
                      if (!data.isMainFrame ||
                          !_trusted(data.origin) ||
                          !mounted) {
                        return false;
                      }
                      final box = this.context.findRenderObject() as RenderBox?;
                      final shareOrigin = box == null
                          ? const Rect.fromLTWH(0, 0, 1, 1)
                          : box.localToGlobal(Offset.zero) & box.size;
                      return _downloads.receive(data.args, shareOrigin);
                    },
                  );
                },
                shouldOverrideUrlLoading: (_, navigation) async {
                  final url = navigation.request.url;
                  if (_trusted(url)) return NavigationActionPolicy.ALLOW;
                  if (url != null && navigation.isForMainFrame != false) {
                    await _openExternal(url);
                  }
                  return NavigationActionPolicy.CANCEL;
                },
                onCreateWindow: (controller, request) async {
                  final url = request.request.url;
                  if (_trusted(url)) {
                    await controller.loadUrl(urlRequest: URLRequest(url: url));
                  } else if (url != null) {
                    await _openExternal(url);
                  }
                  return false;
                },
                onPermissionRequest: (_, request) => _permission(request),
                onDownloadStarting: (controller, request) async {
                  final cancel = DownloadStartResponse(
                    handled: true,
                    action: DownloadStartResponseAction.CANCEL,
                  );
                  final url = request.url;
                  if (!_trusted(await controller.getUrl())) return cancel;
                  if (!_trusted(url) && url.scheme != 'blob') return cancel;
                  await controller.evaluateJavascript(
                    source:
                        'void window.pluralisSaveDownload?.('
                        '${jsonEncode(url.toString())},'
                        '${jsonEncode(request.suggestedFilename)});',
                  );
                  return cancel;
                },
                onLoadStart: (_, _) {
                  if (mounted) setState(() => _failed = false);
                },
                onProgressChanged: (_, value) {
                  if (mounted) setState(() => _progress = value / 100);
                },
                onReceivedError: (_, request, _) {
                  if (mounted && request.isForMainFrame == true) {
                    setState(() => _failed = true);
                  }
                },
              ),
              if (!_failed && _progress < 1)
                Align(
                  alignment: Alignment.topCenter,
                  child: LinearProgressIndicator(
                    value: _progress == 0 ? null : _progress,
                  ),
                ),
              if (_failed)
                Positioned.fill(
                  child: ColoredBox(
                    color: Theme.of(context).colorScheme.surface,
                    child: Center(
                      child: Padding(
                        padding: const EdgeInsets.all(24),
                        child: Column(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            const Icon(Icons.cloud_off_outlined, size: 48),
                            const SizedBox(height: 16),
                            Text(
                              'Não foi possível abrir o Pluralis',
                              textAlign: TextAlign.center,
                              style: Theme.of(context).textTheme.titleLarge,
                            ),
                            const SizedBox(height: 8),
                            const Text(
                              'Verifique a conexão e tente novamente.',
                            ),
                            const SizedBox(height: 20),
                            FilledButton(
                              onPressed: _retry,
                              child: const Text('Tentar novamente'),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}
