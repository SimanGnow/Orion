package com.orion.query.mongo;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.query.Query;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MongoQueryBuilderTest {

    @Test
    void propertyRefMapsIdGetterToMongoIdField() {
        Query query = MongoQueryBuilder.create()
                .eq(SampleDocument::getId, "doc-1")
                .build();

        assertThat(query.getQueryObject())
                .containsEntry("_id", "doc-1")
                .doesNotContainKey("id");
    }

    @Test
    void skipsNullBlankAndEmptyValues() {
        Query query = MongoQueryBuilder.create()
                .eq("name", "")
                .eq("age", null)
                .in("tags", List.of())
                .notIn("blocked", null)
                .contains("keyword", "  ", true)
                .eq("status", "OPEN")
                .build();

        assertThat(query.getQueryObject())
                .containsOnlyKeys("status")
                .containsEntry("status", "OPEN");
    }

    @Test
    void appliesProjectionIncludeAndExclude() {
        Query query = MongoQueryBuilder.create()
                .include("name", "status")
                .exclude("internalNote")
                .build();

        assertThat(query.getFieldsObject())
                .containsEntry("name", 1)
                .containsEntry("status", 1)
                .containsEntry("internalNote", 0);
    }

    @Test
    void rawDocumentCanBeCombinedWithAdditionalCriteria() {
        Document raw = new Document("tenantId", "tenant-a");

        Query query = MongoQueryBuilder.create()
                .raw(raw)
                .gte("createdAt", 100L)
                .lt("createdAt", 200L)
                .eq("status", "OPEN")
                .build();

        Document queryObject = query.getQueryObject();
        assertThat(queryObject).containsEntry("tenantId", "tenant-a");
        assertThat((List<Document>) queryObject.get("$and"))
                .anySatisfy(criteria -> assertThat(criteria).containsEntry("status", "OPEN"))
                .anySatisfy(criteria -> assertThat((Document) criteria.get("createdAt"))
                        .containsEntry("$gte", 100L))
                .anySatisfy(criteria -> assertThat((Document) criteria.get("createdAt"))
                        .containsEntry("$lt", 200L));
    }

    @Test
    void supportsOrGroupsAndSort() {
        Query query = MongoQueryBuilder.create()
                .orGroup(group -> group.eq("status", "OPEN").eq("priority", "HIGH"))
                .sort(Sort.by(Sort.Order.desc("createdAt")))
                .build();

        assertThat(query.getQueryObject()).containsKey("$or");
        assertThat(query.getSortObject()).containsEntry("createdAt", -1);
    }

    static final class SampleDocument {
        private String id;

        public String getId() {
            return id;
        }
    }
}
