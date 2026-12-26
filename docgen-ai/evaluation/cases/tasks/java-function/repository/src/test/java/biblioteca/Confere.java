package biblioteca;

import java.util.Objects;

/** As comparações dos testes. */
final class Confere {

  static void igual(Object esperado, Object obtido) {
    if (!Objects.equals(esperado, obtido)) {
      throw new AssertionError("esperado " + esperado + ", obtido " + obtido);
    }
  }

  static void lanca(Class<? extends Exception> esperada, Runnable acao) {
    try {
      acao.run();
    } catch (Exception e) {
      igual(esperada, e.getClass());
      return;
    }
    throw new AssertionError("esperada " + esperada.getSimpleName() + ", e nada foi lançado");
  }

  private Confere() {}
}
