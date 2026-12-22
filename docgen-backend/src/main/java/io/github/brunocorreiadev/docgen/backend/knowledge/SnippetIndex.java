package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.files.FileLimits;
import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.backend.search.Bm25;
import io.github.brunocorreiadev.docgen.backend.search.CodeTerms;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The words of a project's chunks, in memory (D-46, item 6). It keeps which terms each chunk has
 * and on which lines it is, never its text, so the repository's code does not stay in memory or
 * reach the database; whoever needs the text reads it again through the guardian.
 *
 * <p>Not thread-safe: {@link SnippetService} holds its lock.
 */
final class SnippetIndex {

  /** Bounds of the index: a larger repository is indexed in part and says so. */
  record Limits(long maxChars, int maxTerms, int maxFileBytes) {
    /** About four times the size of DocGen itself; some 100 MB of memory at the very most. */
    static final Limits DEFAULT =
        new Limits(16_000_000, 1_000_000, FileLimits.DEFAULT.maxFileBytes());
  }

  /** The file's name and folder count this many times: the class a method is in is not in it. */
  private static final int PATH_WEIGHT = 2;

  /** Generated files with many words and no knowledge. */
  private static final Set<String> GENERATED =
      Set.of(
          "package-lock.json",
          "npm-shrinkwrap.json",
          "yarn.lock",
          "pnpm-lock.yaml",
          "uv.lock",
          "poetry.lock",
          "cargo.lock",
          "go.sum",
          "gradle.lockfile");

  /**
   * One chunk: its terms as sorted numbers of the dictionary, with how often each occurs.
   *
   * @param length the chunk's length in terms
   */
  private record Entry(int startLine, int endLine, int[] terms, int[] frequencies, int length) {}

  /**
   * @param textHash tells whether the text read later is the one that was indexed
   */
  private record IndexedFile(
      long size, long modifiedNanos, int chars, int textHash, List<Entry> chunks) {}

  /** A chunk that has at least one of the words. */
  record Hit(String path, int startLine, int endLine, double score, int textHash) {}

  private final Limits limits;
  private final Map<String, Integer> dictionary = new HashMap<>();
  private final Map<String, IndexedFile> files = new TreeMap<>();
  private long chars;
  private boolean truncated;

  SnippetIndex(Limits limits) {
    this.limits = limits;
  }

  /** Whether part of the repository is not in the index. */
  boolean truncated() {
    return truncated;
  }

  /**
   * Brings the index up to date, reading only files that are new or changed.
   *
   * @return how many files were read
   */
  int update(List<InventoryEntry> inventory, ModuleMapper.Contents contents) {
    if (dictionary.size() >= limits.maxTerms()) {
      // Words of files long gone are never removed one by one; starting over drops them all.
      dictionary.clear();
      files.clear();
      chars = 0;
    }
    Set<String> present = new HashSet<>();
    inventory.forEach(file -> present.add(file.path()));
    files
        .entrySet()
        .removeIf(e -> {
          boolean gone = !present.contains(e.getKey());
          if (gone) {
            chars -= e.getValue().chars();
          }
          return gone;
        });

    truncated = false;
    int read = 0;
    // Files near the root first: when the limit is reached, what stays out is the deepest.
    List<InventoryEntry> ordered = new ArrayList<>(inventory);
    ordered.sort(Comparator.comparingInt(SnippetIndex::depth).thenComparing(InventoryEntry::path));
    for (InventoryEntry file : ordered) {
      if (isGenerated(file.path()) || file.size() > limits.maxFileBytes()) {
        continue; // The guardian reads no file over its limit, here or for a model.
      }
      IndexedFile known = files.get(file.path());
      if (known != null
          && known.size() == file.size()
          && known.modifiedNanos() == file.modifiedNanos()) {
        continue;
      }
      if (known != null) {
        files.remove(file.path());
        chars -= known.chars();
      }
      if (chars + file.size() > limits.maxChars()) {
        truncated = true;
        continue;
      }
      read++;
      String content = contents.read(file.path());
      // A file that cannot be read is kept without chunks, so it is not tried again every time.
      IndexedFile indexed =
          content == null
              ? new IndexedFile(file.size(), file.modifiedNanos(), 0, 0, List.of())
              : index(file, content);
      files.put(file.path(), indexed);
      chars += indexed.chars();
    }
    return read;
  }

  private static int depth(InventoryEntry file) {
    return (int) file.path().chars().filter(c -> c == '/').count();
  }

  static boolean isGenerated(String path) {
    String name = RepositoryPaths.name(path).toLowerCase(Locale.ROOT);
    return GENERATED.contains(name)
        || name.endsWith(".min.js")
        || name.endsWith(".min.css")
        || name.endsWith(".map")
        || name.endsWith(".svg");
  }

  private IndexedFile index(InventoryEntry file, String content) {
    List<String> pathTerms =
        CodeTerms.of(
            RepositoryPaths.name(RepositoryPaths.parent(file.path()))
                + " "
                + RepositoryPaths.name(file.path()));
    List<Entry> entries = new ArrayList<>();
    for (Chunker.Chunk chunk : Chunker.chunk(file.path(), content)) {
      Map<Integer, Integer> frequencies = new TreeMap<>();
      int length = count(frequencies, CodeTerms.of(chunk.text()), 1);
      if (length == 0) {
        continue; // Only symbols: the path's words alone would make it the best match.
      }
      length += count(frequencies, pathTerms, PATH_WEIGHT);
      int[] terms = new int[frequencies.size()];
      int[] counts = new int[terms.length];
      int i = 0;
      for (Map.Entry<Integer, Integer> frequency : frequencies.entrySet()) {
        terms[i] = frequency.getKey();
        counts[i++] = frequency.getValue();
      }
      entries.add(new Entry(chunk.startLine(), chunk.endLine(), terms, counts, length));
    }
    return new IndexedFile(
        file.size(), file.modifiedNanos(), content.length(), content.hashCode(), entries);
  }

  private int count(Map<Integer, Integer> frequencies, List<String> terms, int weight) {
    int length = 0;
    for (String term : terms) {
      Integer id = dictionary.get(term);
      if (id == null) {
        if (dictionary.size() >= limits.maxTerms()) {
          truncated = true;
          continue;
        }
        id = dictionary.size();
        dictionary.put(term, id);
      }
      frequencies.merge(id, weight, Integer::sum);
      length += weight;
    }
    return length;
  }

  /** Every chunk with at least one of the terms, best first; ties by path, then line. */
  List<Hit> search(List<String> terms) {
    int[] ids =
        terms.stream()
            .map(dictionary::get)
            .filter(id -> id != null)
            .mapToInt(Integer::intValue)
            .toArray();
    if (ids.length == 0) {
      return List.of();
    }
    long chunks = 0;
    long length = 0;
    long[] withTerm = new long[ids.length];
    for (IndexedFile file : files.values()) {
      for (Entry entry : file.chunks()) {
        chunks++;
        length += entry.length();
        for (int i = 0; i < ids.length; i++) {
          withTerm[i] += Arrays.binarySearch(entry.terms(), ids[i]) >= 0 ? 1 : 0;
        }
      }
    }
    double average = (double) length / Math.max(1, chunks);
    List<Hit> hits = new ArrayList<>();
    for (Map.Entry<String, IndexedFile> file : files.entrySet()) {
      for (Entry entry : file.getValue().chunks()) {
        double score = 0;
        for (int i = 0; i < ids.length; i++) {
          int at = Arrays.binarySearch(entry.terms(), ids[i]);
          if (at >= 0) {
            score +=
                Bm25.term(
                    Bm25.idf(chunks, withTerm[i]),
                    entry.frequencies()[at],
                    entry.length(),
                    average);
          }
        }
        if (score > 0) {
          hits.add(
              new Hit(
                  file.getKey(),
                  entry.startLine(),
                  entry.endLine(),
                  score,
                  file.getValue().textHash()));
        }
      }
    }
    hits.sort(
        Comparator.comparingDouble(Hit::score)
            .reversed()
            .thenComparing(Hit::path)
            .thenComparingInt(Hit::startLine));
    return hits;
  }
}
