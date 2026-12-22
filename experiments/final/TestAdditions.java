import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.Trees;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import javax.tools.ToolProvider;

// Parse without compiling or executing any submitted code. Only new imports and
// new JUnit methods can be removed to recover the original test source.
class TestAdditions {
  static final Set<String> TESTS =
      Set.of("Test", "ParameterizedTest", "RepeatedTest", "TestFactory", "TestTemplate");

  static String normalized(String text) {
    return text.replace("\r\n", "\n").replaceAll("(?m)^[ \\t]*\\n", "");
  }

  // Visit member classes annotated with @Nested, never method bodies or local classes.
  static void visitMethods(
      List<? extends Tree> members, String owner, BiConsumer<String, MethodTree> visit) {
    for (var member : members) {
      if (member instanceof MethodTree method) {
        visit.accept(owner + method.getName(), method);
      } else if (member instanceof ClassTree type && (owner.isEmpty() || isNested(type))) {
        visitMethods(type.getMembers(), owner + type.getSimpleName() + ".", visit);
      }
    }
  }

  static boolean isNested(ClassTree type) {
    return type.getModifiers().getAnnotations().stream()
        .map(a -> a.getAnnotationType().toString())
        .anyMatch(a -> a.equals("Nested") || a.equals("org.junit.jupiter.api.Nested"));
  }

  static boolean isTest(MethodTree method) {
    var annotations =
        method.getModifiers().getAnnotations().stream()
            .map(a -> a.getAnnotationType().toString().replaceFirst("^.*[.]", ""))
            .toList();
    return annotations.stream().anyMatch(TESTS::contains) && !annotations.contains("Disabled");
  }

  static boolean allowed(Path original, Path candidate) throws Exception {
    var compiler = ToolProvider.getSystemJavaCompiler();
    try (var files = compiler.getStandardFileManager(null, null, null)) {
      var units = files.getJavaFileObjectsFromPaths(List.of(original, candidate));
      var task = (JavacTask) compiler.getTask(null, files, null, null, null, units);
      var parsed = new ArrayList<CompilationUnitTree>();
      task.parse().forEach(parsed::add);
      var positions = Trees.instance(task).getSourcePositions();
      var before = parsed.get(0);
      var after = parsed.get(1);
      var imports = new HashSet<String>();
      before.getImports().forEach(i -> imports.add(i.toString()));
      var names = new HashSet<String>();
      visitMethods(before.getTypeDecls(), "", (name, method) -> names.add(name));
      var remove = new ArrayList<Tree>();
      for (var i : after.getImports()) {
        if (!imports.contains(i.toString())) remove.add(i);
      }
      int importsAdded = remove.size();
      visitMethods(
          after.getTypeDecls(),
          "",
          (name, method) -> {
            if (!names.contains(name) && isTest(method)) remove.add(method);
          });
      if (remove.size() == importsAdded) return false;
      var source = new StringBuilder(Files.readString(candidate));
      for (var node : remove.reversed()) {
        source.delete(
            (int) positions.getStartPosition(after, node),
            (int) positions.getEndPosition(after, node));
      }
      return normalized(Files.readString(original)).equals(normalized(source.toString()));
    }
  }

  public static void main(String[] args) throws Exception {
    if (!allowed(Path.of(args[0]), Path.of(args[1]))) System.exit(1);
  }
}
