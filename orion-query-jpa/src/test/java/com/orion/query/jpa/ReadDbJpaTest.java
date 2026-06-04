package com.orion.query.jpa;

import com.querydsl.core.types.Predicate;
import com.querydsl.core.types.dsl.PathBuilder;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P1-5 review followup [P2] 回归：构造注入 {@link EntityManager} 的 {@link ReadDb} 必须能独立工作，
 * 不依赖任何静态上下文（{@code QueryDslHelper}）——注册即用、首次查询不 NPE。用 H2 + Hibernate 真跑。
 */
class ReadDbJpaTest {

    private static EntityManagerFactory emf;
    private static EntityManager em;

    @BeforeAll
    static void setUp() {
        emf = Persistence.createEntityManagerFactory("orion-query-jpa-it");
        em = emf.createEntityManager();
        em.getTransaction().begin();
        em.persist(new Sample(1L, "alpha"));
        em.persist(new Sample(2L, "beta"));
        em.persist(new Sample(3L, "alphabet"));
        em.getTransaction().commit();
    }

    @AfterAll
    static void tearDown() {
        if (em != null) {
            em.close();
        }
        if (emf != null) {
            emf.close();
        }
    }

    private static PathBuilder<Sample> root() {
        return new PathBuilder<>(Sample.class, "sample");
    }

    @Test
    void constructorInjectedReadDbCountsWithoutStaticContext() {
        ReadDb readDb = new ReadDb(em);
        assertThat(readDb.count(root(), null)).isEqualTo(3L);
    }

    @Test
    void listAppliesQuerydslWrapperPredicate() {
        ReadDb readDb = new ReadDb(em);
        PathBuilder<Sample> root = root();
        Predicate predicate = QuerydslWrapper.create()
                .startsWith(root.getString("name"), "alpha")
                .build();

        List<Sample> matches = readDb.list(root, predicate, Sort.unsorted());

        assertThat(matches).extracting(Sample::getName)
                .containsExactlyInAnyOrder("alpha", "alphabet");
    }

    @Test
    void pageReturnsRequestedSlice() {
        ReadDb readDb = new ReadDb(em);
        PathBuilder<Sample> root = root();

        var page = readDb.page(root, (Predicate) null, PageRequest.of(0, 2, Sort.by("name")));

        assertThat(page.getTotalElements()).isEqualTo(3L);
        assertThat(page.getContent()).hasSize(2);
    }
}
