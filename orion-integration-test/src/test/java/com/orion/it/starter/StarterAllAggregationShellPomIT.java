package com.orion.it.starter;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GA-4 review followup ②(b) 隔离补强：直接断言 {@code orion-spring-boot-starter} 聚合壳
 * 的 pom.xml <b>直接声明</b>了三个子 starter（core / jpa / redis）作为 compile-scope 依赖。
 *
 * <p><b>背景</b>：{@link StarterAllAggregationShellIT} 用 {@code ExampleApp} 启动验证聚合壳
 * 装配链路，但 {@code example-bootstrap/pom.xml} 本身已直接依赖 {@code orion-spring-boot-starter-jpa}
 * + {@code orion-spring-boot-starter-redis}，{@code orion-integration-test/pom.xml} 还直接依赖
 * {@code orion-spring-boot-starter-core}。即使聚合壳 pom 丢了三个子 starter 依赖，
 * {@link StarterAllAggregationShellIT} 也会因 classpath 已被其他路径补齐而假绿，
 * 无法严格证明「仅切旧 artifactId 即启动」。
 *
 * <p><b>本测试的隔离方式</b>：不依赖运行期 classpath，直接解析聚合壳 pom.xml 的声明，
 * 断言三个子 starter 都是 compile-scope、非 optional、非 test-scope。这是「POM 模型层」的
 * 静态断言，与 classpath 解析路径正交——任何一条路径断裂都会被捕获。
 *
 * <p>实现：原生 {@code javax.xml.parsers}，零新依赖（与 {@code MavenReactorCycleTest} 同体例）。
 */
@DisplayName("GA-4 review ②(b) starter-all 聚合壳 pom 直接依赖隔离断言")
class StarterAllAggregationShellPomIT {

    private static final String ORION_GROUP_ID = "com.orion";

    /** 聚合壳必须直接声明的三个子 starter（compile-scope、非 optional）。 */
    private static final List<String> REQUIRED_SUB_STARTERS = List.of(
            "orion-spring-boot-starter-core",
            "orion-spring-boot-starter-jpa",
            "orion-spring-boot-starter-redis"
    );

    @Test
    @DisplayName("orion-spring-boot-starter pom 直接声明 core/jpa/redis 三个子 starter（compile, 非 optional）")
    void aggregationShellDirectlyDeclaresSubStarters() throws Exception {
        File pomFile = locateAggregationShellPom();
        Map<String, DependencyDecl> directDeps = parseDirectDependencies(pomFile);

        for (String required : REQUIRED_SUB_STARTERS) {
            DependencyDecl decl = directDeps.get(required);
            assertThat(decl)
                    .as("聚合壳 pom 必须直接声明 %s（缺失即「仅切 artifactId」兼容路径断裂）",
                            required)
                    .isNotNull();
            assertThat(decl.scope)
                    .as("%s 的 scope 必须为 compile（默认）或 runtime——test/provided/optional 会阻断传递",
                            required)
                    .isIn(null, "compile", "runtime");
            assertThat(decl.optional)
                    .as("%s 不得标记 <optional>true</optional>——optional 不向业务方传递",
                            required)
                    .isNotEqualTo("true");
        }
    }

    /**
     * 解析 pom.xml 顶层 {@code <dependencies>} 下的直接依赖（不递归 dependencyManagement / profiles）。
     * <p>键 = artifactId，值 = scope / optional 解析结果。
     */
    private static Map<String, DependencyDecl> parseDirectDependencies(File pomFile)
            throws ParserConfigurationException, IOException, SAXException {
        DocumentBuilder builder = newSafeXmlBuilder();
        Document doc = builder.parse(pomFile);
        Element root = doc.getDocumentElement();

        Map<String, DependencyDecl> result = new LinkedHashMap<>();
        NodeList depsNodes = root.getElementsByTagName("dependencies");
        for (int i = 0; i < depsNodes.getLength(); i++) {
            Node depsNode = depsNodes.item(i);
            // 只看顶层 <dependencies>，跳过 <dependencyManagement> / <profiles> 内嵌的
            if (depsNode.getParentNode() != root) continue;
            NodeList depList = ((Element) depsNode).getElementsByTagName("dependency");
            for (int j = 0; j < depList.getLength(); j++) {
                Element d = (Element) depList.item(j);
                String groupId = firstChildText(d, "groupId");
                String artifactId = firstChildText(d, "artifactId");
                if (!ORION_GROUP_ID.equals(groupId) || artifactId == null) continue;
                result.put(artifactId, new DependencyDecl(
                        firstChildText(d, "scope"),
                        firstChildText(d, "optional")
                ));
            }
        }
        return result;
    }

    /** 从测试模块向上找 reactor 根，再定位 {@code orion-spring-boot-starter/pom.xml}。 */
    private static File locateAggregationShellPom() {
        Path here = Paths.get("").toAbsolutePath();
        // surefire 工作目录 = orion-integration-test；向上一级是 reactor 根
        Path reactorRoot = here.getParent();
        if (reactorRoot == null || !reactorRoot.resolve("pom.xml").toFile().isFile()) {
            // 兜底：从 reactor 根直接调起
            if (here.resolve("pom.xml").toFile().isFile()
                    && here.resolve("orion-integration-test").toFile().isDirectory()) {
                reactorRoot = here;
            } else {
                throw new IllegalStateException("无法定位 reactor 根 pom；当前工作目录: " + here);
            }
        }
        File pomFile = reactorRoot.resolve("orion-spring-boot-starter/pom.xml").toFile();
        assertThat(pomFile.isFile())
                .as("聚合壳 pom.xml 必须存在: %s", pomFile.getAbsolutePath())
                .isTrue();
        return pomFile;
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

    private record DependencyDecl(String scope, String optional) {
    }
}
