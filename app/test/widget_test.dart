import 'package:flutter_test/flutter_test.dart';
import 'package:pluralis/main.dart';

void main() {
  testWidgets('recusa servidor sem HTTPS antes de abrir o Pluralis', (
    tester,
  ) async {
    await tester.pumpWidget(const PluralisApp(url: 'http://pluralis.page'));

    expect(find.text('Endereço do Pluralis inválido.'), findsOneWidget);
    expect(find.byType(PortalScreen), findsNothing);
  });
}
