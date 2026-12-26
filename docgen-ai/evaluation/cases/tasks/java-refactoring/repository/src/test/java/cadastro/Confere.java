package cadastro;

import java.util.Objects;

/** As comparações dos testes. */
final class Confere {

  static void igual(Object esperado, Object obtido) {
    if (!Objects.equals(esperado, obtido)) {
      throw new AssertionError("esperado " + esperado + ", obtido " + obtido);
    }
  }

  private Confere() {}
}
