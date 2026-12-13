package ro.upb.sasps.smarthome.benchmarks;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import ro.upb.sasps.smarthome.benchmarks.ComplexityCounter.CategoryComplexity;
import ro.upb.sasps.smarthome.benchmarks.ComplexityCounter.MethodComplexity;

class ComplexityCounterTest {

  /** Fixed mock source; the comment on each unit gives its expected complexity. */
  private static final String MOCK_SOURCE =
      """
      package demo;

      import java.util.function.IntPredicate;

      abstract class Demo {
        // 2: 1 + ?:
        static final IntPredicate POSITIVE = x -> x > 0 ? true : false;

        // not a unit: no body
        abstract void noBody();

        // 1
        Demo() {}

        // 8: 1 + if + && + for + ?: + catch + || (in the lambda) + ?:
        int branches(int a, boolean b, boolean c) {
          if (b && c) {
            a++;
          }
          for (int i = 0; i < a; i++) {
            a += i % 2 == 0 ? 1 : 2;
          }
          try {
            a = Integer.parseInt("1");
          } catch (NumberFormatException e) {
            a = 0;
          }
          IntPredicate either = x -> x < 0 || x > 9;
          return either.test(a) ? 1 : 0;
        }

        // 4: 1 + two labels in "case 1, 2" + "case 3"; default is not counted
        int kind(int value) {
          return switch (value) {
            case 1, 2 -> 10;
            case 3 -> 20;
            default -> 0;
          };
        }

        // 2: 1 + if
        record Point(int x) {
          Point {
            if (x < 0) {
              throw new IllegalArgumentException();
            }
          }
        }
      }
      """;

  @Test
  void countsDecisionPointsPerMethodAndSkipsMethodsWithoutBody() throws IOException {
    List<ComplexityCounter.MethodComplexity> methods =
        new ComplexityCounter().measure(MOCK_SOURCE, "Demo.java");

    assertEquals(
        List.of(2, 1, 8, 4, 2),
        methods.stream().map(ComplexityCounter.MethodComplexity::complexity).toList());
  }

  @Test
  void summarizesEmptyCategoryAsZeros() {
    assertEquals(
        new CategoryComplexity(0, 0, 0, 0.0, 0.0, new TreeMap<>(), List.of()),
        ComplexityCounter.summarize(List.of()));
  }

  @Test
  void summarizesOddCountOfMethods() {
    MethodComplexity b2 = method("B.java", 2, 8);
    MethodComplexity a3 = method("A.java", 3, 3);
    MethodComplexity a15 = method("A.java", 15, 2);
    MethodComplexity a9 = method("A.java", 9, 1);
    MethodComplexity b7 = method("B.java", 7, 1);

    // Sorted 1, 1, 2, 3, 8: total 15, mean 3.0, median is the middle value 2.0.
    // Ties at complexity 1 are ordered by file, so A.java comes before B.java.
    assertEquals(
        new CategoryComplexity(
            5, 15, 8, 3.0, 2.0, distribution(1, 2, 2, 1, 3, 1, 8, 1), List.of(b2, a3, a15, a9, b7)),
        ComplexityCounter.summarize(List.of(a3, a9, b2, b7, a15)));
  }

  @Test
  void summarizesEvenCountOfMethodsAndKeepsOnlyTopFive() {
    MethodComplexity c1 = method("C.java", 1, 6);
    MethodComplexity a20 = method("A.java", 20, 4);
    MethodComplexity b10 = method("B.java", 10, 4);
    MethodComplexity a5 = method("A.java", 5, 2);
    MethodComplexity a1 = method("A.java", 1, 1);
    MethodComplexity a30 = method("A.java", 30, 1);

    // Sorted 1, 1, 2, 4, 4, 6: total 18, mean 3.0, median is the mean of 2 and 4.
    // Ties are ordered by file, then line; the sixth method (A.java:30) is cut from the top 5.
    assertEquals(
        new CategoryComplexity(
            6,
            18,
            6,
            3.0,
            3.0,
            distribution(1, 2, 2, 1, 4, 2, 6, 1),
            List.of(c1, a20, b10, a5, a1)),
        ComplexityCounter.summarize(List.of(b10, a30, a20, a5, c1, a1)));
  }

  private static MethodComplexity method(String file, int line, int complexity) {
    return new MethodComplexity(file + ":" + line, file, line, complexity);
  }

  /** Builds a distribution from (complexity, count) pairs. */
  private static SortedMap<Integer, Integer> distribution(int... pairs) {
    SortedMap<Integer, Integer> distribution = new TreeMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      distribution.put(pairs[i], pairs[i + 1]);
    }
    return distribution;
  }
}
