package io.github.brunocorreiadev.docgen.backend.memory;

/**
 * The Okapi BM25 ranking function (D-41), with the usual parameters. A score adds, for each query
 * term in the note, the term's rarity in the memory (IDF) times its saturating frequency in the
 * note, normalized by the note's length against the average: a short note that names the term twice
 * beats a long one that mentions it once.
 */
final class Bm25 {

  /** How fast a repeated term stops adding to the score. */
  static final double K1 = 1.2;

  /** How much a long note is penalized (0: not at all, 1: fully). */
  static final double B = 0.75;

  private Bm25() {}

  /**
   * IDF in the form used by Lucene: never negative, so a term found in most notes still counts a
   * little instead of lowering the score.
   *
   * @param notes number of searchable notes
   * @param withTerm number of them that contain the term
   */
  static double idf(long notes, long withTerm) {
    return Math.log(1 + (notes - withTerm + 0.5) / (withTerm + 0.5));
  }

  /**
   * One term's contribution to a note's score.
   *
   * @param frequency how often the term occurs in the note
   * @param length the note's length in terms
   * @param averageLength the average length of the searchable notes
   */
  static double term(double idf, int frequency, int length, double averageLength) {
    double norm = 1 - B + B * (averageLength > 0 ? length / averageLength : 1);
    return idf * frequency * (K1 + 1) / (frequency + K1 * norm);
  }
}
