package io.github.brunocorreiadev.docgen.desktop.ui;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LatestTest {

  @Test
  void onlyTheLastStartedLoadIsTheLatest() {
    Latest loads = new Latest();
    long first = loads.start();
    assertThat(loads.isLatest(first)).isTrue();

    long second = loads.start();

    assertThat(loads.isLatest(first)).isFalse();
    assertThat(loads.isLatest(second)).isTrue();
  }
}
