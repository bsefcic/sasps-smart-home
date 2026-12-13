package ro.upb.sasps.smarthome.benchmarks;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.CompactConstructorDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.DoStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.SwitchEntry;
import com.github.javaparser.ast.stmt.WhileStmt;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * Measures McCabe cyclomatic complexity per method, over the same source folders and categories as
 * {@link LocCounter}.
 */
public final class ComplexityCounter {

  public static final String DEFINITION =
      "McCabe cyclomatic complexity per method: 1 + if, for, for-each, while, do, catch, ?:, &&,"
          + " ||, each case label (default excluded) and each switch guard. Units are methods with"
          + " a body, constructors and compact constructors, plus lambdas in field initializers;"
          + " lambdas inside a method count toward that method.";

  /** How many of the most complex methods are listed per category. */
  static final int TOP = 5;

  public record MethodComplexity(String method, String file, int line, int complexity) {}

  /**
   * Summary of one category. {@code distribution} maps each complexity value to how many methods
   * have it, in ascending order of complexity.
   */
  public record CategoryComplexity(
      int methods,
      int total,
      int max,
      double mean,
      double median,
      SortedMap<Integer, Integer> distribution,
      List<MethodComplexity> mostComplex) {}

  public record ComplexityReport(
      String definition,
      Map<String, List<String>> categoryRoots,
      Map<String, CategoryComplexity> categories) {}

  private final JavaParser parser =
      new JavaParser(
          new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21));

  public ComplexityReport count(Path root) throws IOException {
    Path base = root.toAbsolutePath().normalize();
    Map<String, List<String>> categoryRoots = new LinkedHashMap<>();
    Map<String, CategoryComplexity> categories = new LinkedHashMap<>();
    for (Map.Entry<String, List<Path>> entry : LocCounter.sourceRoots(base).entrySet()) {
      List<String> relativeRoots = new ArrayList<>();
      List<MethodComplexity> methods = new ArrayList<>();
      for (Path sourceRoot : entry.getValue()) {
        relativeRoots.add(relative(base, sourceRoot));
        for (Path file : LocCounter.javaFiles(sourceRoot)) {
          methods.addAll(
              measure(Files.readString(file, StandardCharsets.UTF_8), relative(base, file)));
        }
      }
      categoryRoots.put(entry.getKey(), List.copyOf(relativeRoots));
      categories.put(entry.getKey(), summarize(methods));
    }
    return new ComplexityReport(DEFINITION, categoryRoots, categories);
  }

  /** Complexity of every unit in one source file. */
  List<MethodComplexity> measure(String source, String file) throws IOException {
    ParseResult<CompilationUnit> result = parser.parse(source);
    if (!result.isSuccessful() || result.getResult().isEmpty()) {
      throw new IOException("Cannot parse " + file + ": " + result.getProblems());
    }
    List<MethodComplexity> methods = new ArrayList<>();
    for (Node unit : result.getResult().get().findAll(Node.class, ComplexityCounter::isUnit)) {
      int line = unit.getBegin().map(position -> position.line).orElse(0);
      methods.add(new MethodComplexity(name(unit), file, line, 1 + decisions(unit)));
    }
    return methods;
  }

  static CategoryComplexity summarize(List<MethodComplexity> methods) {
    if (methods.isEmpty()) {
      return new CategoryComplexity(0, 0, 0, 0, 0, new TreeMap<>(), List.of());
    }
    SortedMap<Integer, Integer> distribution = new TreeMap<>();
    for (MethodComplexity method : methods) {
      distribution.merge(method.complexity(), 1, Integer::sum);
    }
    List<MethodComplexity> sorted =
        methods.stream()
            .sorted(
                Comparator.comparingInt(MethodComplexity::complexity)
                    .reversed()
                    .thenComparing(MethodComplexity::file)
                    .thenComparingInt(MethodComplexity::line))
            .toList();
    Stats stats = Stats.of(methods.stream().map(method -> (double) method.complexity()).toList());
    int total = methods.stream().mapToInt(MethodComplexity::complexity).sum();
    return new CategoryComplexity(
        methods.size(),
        total,
        sorted.get(0).complexity(),
        (double) total / methods.size(),
        stats.median(),
        Collections.unmodifiableSortedMap(distribution),
        sorted.subList(0, Math.min(TOP, sorted.size())));
  }

  /** A method with a body, a constructor, a compact constructor or a field-level lambda. */
  private static boolean isUnit(Node node) {
    if (node instanceof MethodDeclaration method) {
      return method.getBody().isPresent();
    }
    if (node instanceof CallableDeclaration<?> || node instanceof CompactConstructorDeclaration) {
      return true;
    }
    return node instanceof LambdaExpr
        && ancestor(
                node,
                parent ->
                    parent instanceof CallableDeclaration<?>
                        || parent instanceof CompactConstructorDeclaration
                        || parent instanceof LambdaExpr)
            .isEmpty();
  }

  /** Nearest ancestor matching {@code test}; avoids JavaParser's generic varargs lookup. */
  private static Optional<Node> ancestor(Node node, Predicate<Node> test) {
    Optional<Node> parent = node.getParentNode();
    while (parent.isPresent() && !test.test(parent.get())) {
      parent = parent.get().getParentNode();
    }
    return parent;
  }

  /** Decision points under {@code node}, without entering nested methods or types. */
  private static int decisions(Node node) {
    int count = 0;
    for (Node child : node.getChildNodes()) {
      if (child instanceof CallableDeclaration<?>
          || child instanceof CompactConstructorDeclaration
          || child instanceof TypeDeclaration<?>) {
        continue;
      }
      count += decisionsAt(child) + decisions(child);
    }
    return count;
  }

  private static int decisionsAt(Node node) {
    if (node instanceof IfStmt
        || node instanceof ForStmt
        || node instanceof ForEachStmt
        || node instanceof WhileStmt
        || node instanceof DoStmt
        || node instanceof CatchClause
        || node instanceof ConditionalExpr) {
      return 1;
    }
    if (node instanceof BinaryExpr binary) {
      return binary.getOperator() == BinaryExpr.Operator.AND
              || binary.getOperator() == BinaryExpr.Operator.OR
          ? 1
          : 0;
    }
    if (node instanceof SwitchEntry entry) {
      return entry.getLabels().size() + (entry.getGuard().isPresent() ? 1 : 0);
    }
    return 0;
  }

  private static String name(Node unit) {
    String type =
        ancestor(unit, parent -> parent instanceof TypeDeclaration<?>)
            .map(parent -> ((TypeDeclaration<?>) parent).getNameAsString())
            .orElse("?");
    if (unit instanceof CallableDeclaration<?> callable) {
      return type + "." + callable.getSignature().asString();
    }
    if (unit instanceof CompactConstructorDeclaration compact) {
      return type + "." + compact.getNameAsString() + " (compact constructor)";
    }
    String field =
        ancestor(unit, parent -> parent instanceof VariableDeclarator)
            .map(parent -> ((VariableDeclarator) parent).getNameAsString())
            .orElse("?");
    return type + "." + field + " (lambda)";
  }

  private static String relative(Path base, Path path) {
    return base.relativize(path).toString().replace('\\', '/');
  }
}
