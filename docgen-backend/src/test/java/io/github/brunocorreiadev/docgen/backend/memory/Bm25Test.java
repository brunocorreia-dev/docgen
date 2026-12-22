package io.github.brunocorreiadev.docgen.backend.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class Bm25Test {

  @Test
  void idfFollowsTheLuceneFormula() {
    // ln(1 + (10 - 2 + 0.5) / (2 + 0.5)) = ln(4.4)
    assertThat(Bm25.idf(10, 2)).isCloseTo(Math.log(4.4), within(1e-12));
  }

  @Test
  void aRarerTermWeighsMoreAndACommonOneIsNeverNegative() {
    assertThat(Bm25.idf(100, 1)).isGreaterThan(Bm25.idf(100, 50));
    assertThat(Bm25.idf(100, 100)).isPositive();
  }

  @Test
  void aRepeatedTermSaturates() {
    double once = Bm25.term(1, 1, 10, 10);
    double twice = Bm25.term(1, 2, 10, 10);
    double often = Bm25.term(1, 50, 10, 10);

    assertThat(twice).isGreaterThan(once).isLessThan(2 * once);
    assertThat(often).isLessThan(Bm25.K1 + 1);
  }

  @Test
  void aLongerNoteScoresLessForTheSameFrequency() {
    assertThat(Bm25.term(1, 1, 5, 10)).isGreaterThan(Bm25.term(1, 1, 40, 10));
    // An average-length note: idf * f * (k1 + 1) / (f + k1).
    assertThat(Bm25.term(2, 1, 10, 10)).isCloseTo(2 * 2.2 / 2.2, within(1e-12));
  }
}
