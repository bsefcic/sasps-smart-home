package ro.upb.sasps.smarthome.benchmarks;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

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
}
