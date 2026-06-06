package com.orion.it.arch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P1-9 Step 2 主规则：Maven reactor 模块循环依赖检测。
 *
 * <p>静态扫描整个 reactor 的 {@code pom.xml}，构建 {@code com.orion:*} 模块依赖图
 * （仅 {@code compile / runtime / provided} 作用域；忽略 {@code test} 与 {@code import}），
 * 用 Tarjan 强连通分量算法检测非平凡 SCC（节点数 &gt; 1）。任何 SCC 即模块循环依赖。</p>
 *
 * <p>为什么是主规则而非 {@link PackageCycleTest}：
 * Maven 模块边界与 Java 包名不一一对应——例如多个 starter 都在 {@code com.orion.starter.*}，
 * 多个 example 子模块都在 {@code com.orion.example.*}，按包名切片的 ArchUnit 循环检测会把
 * 它们当作同一切片，看不出 Maven 模块层面的循环。本测试直接读 pom 依赖图，是真模块循环的判定。</p>
 *
 * <p>实现：原生 {@code javax.xml.parsers}，零新依赖。</p>
 */
@DisplayName("Maven reactor 模块循环依赖检测 (P1-9 Step 2 主规则)")
class MavenReactorCycleTest {

    /** 允许参与依赖图的 scope（其它如 test / import 忽略）。 */
    private static final Set<String> COMPILE_SCOPES = Set.of("compile", "runtime", "provided");

    private static final String ORION_GROUP_ID = "com.orion";

    @Test
    @DisplayName("reactor 内所有 com.orion:* 模块的 compile/runtime/provided 依赖图无循环")
    void noModuleCycles() throws Exception {
        Path reactorRoot = locateReactorRoot();
        Map<String, Set<String>> graph = buildOrionModuleGraph(reactorRoot);

        List<List<String>> nonTrivialSccs = tarjanScc(graph);

        assertThat(nonTrivialSccs)
                .as("reactor 模块依赖图存在循环（SCC 节点数 > 1 或自环）：\n%s\n"
                                + "完整依赖图（com.orion:*，仅 compile/runtime/provided 作用域）：\n%s",
                        formatSccs(nonTrivialSccs), formatGraph(graph))
                .isEmpty();
    }

    /** 从当前测试模块（orion-integration-test）向上找 reactor 根 pom。 */
    private static Path locateReactorRoot() {
        Path here = Paths.get("").toAbsolutePath();
        // surefire 的工作目录是模块目录 (orion-integration-test)；向上一级是 reactor 根
        Path parent = here.getParent();
        if (parent != null && parent.resolve("pom.xml").toFile().isFile()) {
            return parent;
        }
        // 兜底：测试可能被从 reactor 根直接调起
        if (here.resolve("pom.xml").toFile().isFile() && here.resolve("orion-integration-test").toFile().isDirectory()) {
            return here;
        }
        throw new IllegalStateException("无法定位 reactor 根 pom；当前工作目录: " + here);
    }

    /** 递归读取 reactor 所有 pom，构建 com.orion:* → {com.orion:*依赖} 邻接表。 */
    private static Map<String, Set<String>> buildOrionModuleGraph(Path reactorRoot) throws Exception {
        Map<String, Set<String>> graph = new LinkedHashMap<>();
        DocumentBuilder builder = newSafeXmlBuilder();
        collectModule(reactorRoot.resolve("pom.xml").toFile(), graph, builder);
        return graph;
    }

    /** 解析单个 pom：登记 artifactId 与其 com.orion:* 依赖；递归子 {@code <module>}。 */
    private static void collectModule(File pomFile,
                                      Map<String, Set<String>> graph,
                                      DocumentBuilder builder) throws IOException, SAXException {
        Document doc = builder.parse(pomFile);
        Element root = doc.getDocumentElement();

        String artifactId = firstChildText(root, "artifactId");
        // 只登记真实代码模块（pom 聚合壳无 artifactId 也会有；统一登记便于循环检测覆盖）
        if (artifactId != null) {
            Set<String> deps = graph.computeIfAbsent(artifactId, k -> new HashSet<>());

            // 仅扫顶层 <dependencies>（不递归 dependencyManagement / profiles）；
            // 这里只关心 reactor 实际编译时的传递关系，pluginManagement / dependencyManagement
            // 在子模块显式 <dependency> 引用时才会注入，仍会被本扫描看到。
            NodeList depsNodes = root.getElementsByTagName("dependencies");
            for (int i = 0; i < depsNodes.getLength(); i++) {
                Node depsNode = depsNodes.item(i);
                // 跳过 dependencyManagement 内的 <dependencies>
                if (depsNode.getParentNode() != root) continue;
                NodeList dep = ((Element) depsNode).getElementsByTagName("dependency");
                for (int j = 0; j < dep.getLength(); j++) {
                    Element d = (Element) dep.item(j);
                    String groupId = firstChildText(d, "groupId");
                    String aid = firstChildText(d, "artifactId");
                    String scope = firstChildText(d, "scope");
                    if (!ORION_GROUP_ID.equals(groupId) || aid == null) continue;
                    // 默认 scope=compile；compile/runtime/provided 计入图；test/import 忽略
                    String effectiveScope = scope == null || scope.isEmpty() ? "compile" : scope;
                    if (!COMPILE_SCOPES.contains(effectiveScope)) continue;
                    deps.add(aid);
                }
            }
        }

        // 递归子模块（顶层 <modules>，不包含 profile 下的）
        NodeList modulesNodes = root.getElementsByTagName("modules");
        for (int i = 0; i < modulesNodes.getLength(); i++) {
            Node modulesNode = modulesNodes.item(i);
            if (modulesNode.getParentNode() != root) continue;
            NodeList mods = ((Element) modulesNode).getElementsByTagName("module");
            for (int j = 0; j < mods.getLength(); j++) {
                String relPath = mods.item(j).getTextContent().trim();
                File childPom = new File(pomFile.getParentFile(), relPath + "/pom.xml");
                if (childPom.isFile()) {
                    collectModule(childPom, graph, builder);
                }
            }
        }
    }

    /** Tarjan 强连通分量算法；返回非平凡 SCC（&gt;1 节点 或 自环）。 */
    private static List<List<String>> tarjanScc(Map<String, Set<String>> graph) {
        Map<String, Integer> index = new HashMap<>();
        Map<String, Integer> lowlink = new HashMap<>();
        Map<String, Boolean> onStack = new HashMap<>();
        Deque<String> stack = new ArrayDeque<>();
        int[] counter = {0};
        List<List<String>> nonTrivial = new ArrayList<>();

        for (String node : graph.keySet()) {
            if (!index.containsKey(node)) {
                strongConnect(node, graph, index, lowlink, onStack, stack, counter, nonTrivial);
            }
        }
        return nonTrivial;
    }

    private static void strongConnect(String v,
                                      Map<String, Set<String>> graph,
                                      Map<String, Integer> index,
                                      Map<String, Integer> lowlink,
                                      Map<String, Boolean> onStack,
                                      Deque<String> stack,
                                      int[] counter,
                                      List<List<String>> nonTrivial) {
        index.put(v, counter[0]);
        lowlink.put(v, counter[0]);
        counter[0]++;
        stack.push(v);
        onStack.put(v, true);

        for (String w : graph.getOrDefault(v, Set.of())) {
            // 依赖的模块不在 graph 里（如 orion-bom 仅作 dependencyManagement 被 import）时跳过
            if (!graph.containsKey(w)) continue;
            if (!index.containsKey(w)) {
                strongConnect(w, graph, index, lowlink, onStack, stack, counter, nonTrivial);
                lowlink.put(v, Math.min(lowlink.get(v), lowlink.get(w)));
            } else if (onStack.getOrDefault(w, false)) {
                lowlink.put(v, Math.min(lowlink.get(v), index.get(w)));
            }
        }

        if (lowlink.get(v).equals(index.get(v))) {
            List<String> scc = new ArrayList<>();
            String w;
            do {
                w = stack.pop();
                onStack.put(w, false);
                scc.add(w);
            } while (!w.equals(v));
            // 非平凡：节点数 > 1（多模块循环）或单节点自环
            if (scc.size() > 1 || graph.getOrDefault(v, Set.of()).contains(v)) {
                nonTrivial.add(scc);
            }
        }
    }

    private static String firstChildText(Element parent, String tag) {
        NodeList list = parent.getElementsByTagName(tag);
        for (int i = 0; i < list.getLength(); i++) {
            if (list.item(i).getParentNode() == parent) {
                return list.item(i).getTextContent().trim();
            }
        }
        return null;
    }

    private static DocumentBuilder newSafeXmlBuilder() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        // 禁外部实体，避免 XXE（CI 也安全）
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder();
    }

    private static String formatSccs(List<List<String>> sccs) {
        StringBuilder sb = new StringBuilder();
        for (List<String> scc : sccs) {
            sb.append("  - ").append(String.join(" → ", scc));
            sb.append(" → ").append(scc.get(0)).append("\n");
        }
        return sb.length() == 0 ? "(none)" : sb.toString();
    }

    private static String formatGraph(Map<String, Set<String>> graph) {
        StringBuilder sb = new StringBuilder();
        new TreeSet<>(graph.keySet()).forEach(k -> {
            Set<String> v = new TreeSet<>(graph.get(k));
            if (!v.isEmpty()) {
                sb.append("  ").append(k).append(" → ").append(v).append("\n");
            }
        });
        return sb.toString();
    }
}
