package no.einnsyn.backend.tasks.handlers.subscription;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.json.JsonData;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.StringReader;
import java.util.LinkedHashSet;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import no.einnsyn.backend.entities.arkivbase.models.ArkivBaseES;
import no.einnsyn.backend.entities.enhet.EnhetService;
import no.einnsyn.backend.entities.lagretsak.LagretSakRepository;
import no.einnsyn.backend.entities.lagretsoek.LagretSoekService;
import no.einnsyn.backend.entities.mappe.models.MappeES;
import no.einnsyn.backend.entities.moetemappe.models.MoetemappeES;
import no.einnsyn.backend.entities.saksmappe.models.SaksmappeES;
import no.einnsyn.backend.tasks.events.IndexEvent;
import no.einnsyn.backend.utils.ElasticsearchIterator;
import no.einnsyn.backend.utils.TimeConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class SubscriptionMatcher {

  private final EnhetService enhetService;
  private final LagretSakRepository lagretSakRepository;
  private final LagretSoekService lagretSoekService;
  private final ElasticsearchClient esClient;
  private final Gson gson;

  private final String percolatorIndex;

  public SubscriptionMatcher(
      EnhetService enhetService,
      LagretSakRepository lagretSakRepository,
      LagretSoekService lagretSoekService,
      ElasticsearchClient esClient,
      Gson gson,
      @Value("${application.elasticsearch.percolatorIndex}") String percolatorIndex) {
    this.enhetService = enhetService;
    this.lagretSakRepository = lagretSakRepository;
    this.lagretSoekService = lagretSoekService;
    this.esClient = esClient;
    this.gson = gson;
    this.percolatorIndex = percolatorIndex;
  }

  @EventListener
  public void handleIndex(IndexEvent event) {
    var document = event.getDocument();
    if (document instanceof ArkivBaseES arkivBaseDocument) {

      // Most reindexed documents match nothing, spare them the hidden-Enhet lookup
      var isUpdatedMappe = document instanceof MappeES && event.isUpdatedSinceLastIndex();
      if (!isUpdatedMappe && !event.isInsert()) {
        return;
      }

      // Don't match documents from hidden Enhets
      if (enhetService.isSkjult(arkivBaseDocument.getAdministrativEnhet())) {
        log.debug(
            "Do not match against subscriptions for skjult Enhet: {}",
            arkivBaseDocument.getAdministrativEnhet());
        return;
      }

      if (document instanceof MappeES mappeDocument && event.isUpdatedSinceLastIndex()) {
        log.debug("Match against Mappe subscriptions: {}", mappeDocument.getId());
        handleSak(mappeDocument);
      }

      // Inserts are accessible, BaseService.index only marks a document once it is
      if (event.isInsert()) {
        log.debug("Match against search subscriptions: {}", document.getId());
        handleSearch(arkivBaseDocument);
      }
    }
  }

  /**
   * Match MappeES documents against lagretSak.
   *
   * @param mappeDocument the mappe document to match
   */
  private void handleSak(MappeES mappeDocument) {
    var updated = TimeConverter.timestampToInstant(mappeDocument.getUpdated());

    // Update lagretSak where Saksmappe or Moetemappe matches
    if (mappeDocument instanceof SaksmappeES) {
      lagretSakRepository.addHitBySaksmappe(mappeDocument.getId(), updated);
    } else if (mappeDocument instanceof MoetemappeES) {
      lagretSakRepository.addHitByMoetemappe(mappeDocument.getId(), updated);
    }
  }

  /**
   * Add the Enhets the document's Enhets link to (such as the owner municipalities of an
   * intermunicipal company) to its transitive Enhet fields, so a saved search on a linked Enhet
   * also matches the document, as a search does. The links are read now, so a saved search follows
   * later changes to them. Only the percolated copy is changed, not the indexed document.
   *
   * @param document the document to match
   * @return the document as JSON, with the linked Enhets added
   */
  private JsonObject withLinkedEnhets(ArkivBaseES document) {
    var json = gson.toJsonTree(document).getAsJsonObject();
    var linkedEnhets = enhetService.findLinkedFrom(document.getAdministrativEnhetTransitive());
    if (linkedEnhets.isEmpty()) {
      return json;
    }

    var administrativEnhetTransitive = new LinkedHashSet<String>();
    var arkivskaperTransitive = new LinkedHashSet<String>();
    if (document.getAdministrativEnhetTransitive() != null) {
      administrativEnhetTransitive.addAll(document.getAdministrativEnhetTransitive());
    }
    if (document.getArkivskaperTransitive() != null) {
      arkivskaperTransitive.addAll(document.getArkivskaperTransitive());
    }
    for (var linkedEnhet : linkedEnhets) {
      administrativEnhetTransitive.add(linkedEnhet.getId());
      if (linkedEnhet.getIri() != null) {
        arkivskaperTransitive.add(linkedEnhet.getIri());
      }
    }
    json.add("administrativEnhetTransitive", toJsonArray(administrativEnhetTransitive));
    json.add("arkivskaperTransitive", toJsonArray(arkivskaperTransitive));
    return json;
  }

  private static JsonArray toJsonArray(Iterable<String> values) {
    var array = new JsonArray();
    values.forEach(array::add);
    return array;
  }

  /**
   * Match ArkivBaseES documents against percolator queries.
   *
   * @param document the document to match against percolator queries
   */
  private void handleSearch(ArkivBaseES document) {

    // Filter by "søk" type (the old API also saves percolate searches for *mappe)
    var termQuery = Query.of(q -> q.term(t -> t.field("abonnement_type").value("søk")));

    // Percolate query
    var documentString = gson.toJson(withLinkedEnhets(document));
    var documentJsonData = JsonData.from(new StringReader(documentString));
    var percolateQuery =
        Query.of(q -> q.percolate(p -> p.field("query").document(documentJsonData)));

    // Combine queries
    var query = Query.of(q -> q.bool(b -> b.must(percolateQuery, termQuery)));

    var iterator =
        new ElasticsearchIterator<Void>(
            esClient, percolatorIndex, 1000, query, List.of("id", "_doc"), Void.class);

    // One transaction per page of matching LagretSoek
    while (iterator.hasNext()) {
      var lagretSoekIds = iterator.nextBatch().stream().map(Hit::id).toList();
      try {
        log.info(
            "Adding hit for document {} to {} LagretSoek", document.getId(), lagretSoekIds.size());
        lagretSoekService.addHits(lagretSoekIds, document.getId());
      } catch (Exception e) {
        log.error(
            "Failed to add hits for document with id: {}: {}", document.getId(), e.getMessage(), e);
      }
    }
  }
}
