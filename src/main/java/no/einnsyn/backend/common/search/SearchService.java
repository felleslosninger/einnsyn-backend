package no.einnsyn.backend.common.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.SearchType;
import co.elastic.clients.elasticsearch._types.SortMode;
import co.elastic.clients.elasticsearch._types.SortOptions;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.FunctionBoostMode;
import co.elastic.clients.elasticsearch._types.query_dsl.FunctionScore;
import co.elastic.clients.elasticsearch._types.query_dsl.FunctionScoreQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.elasticsearch.core.search.TotalHitsRelation;
import co.elastic.clients.json.JsonpUtils;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import no.einnsyn.backend.common.exceptions.models.BadRequestException;
import no.einnsyn.backend.common.exceptions.models.EInnsynException;
import no.einnsyn.backend.common.exceptions.models.InternalServerErrorException;
import no.einnsyn.backend.common.queryparameters.models.GetParameters;
import no.einnsyn.backend.common.responses.models.PaginatedList;
import no.einnsyn.backend.common.search.models.SearchParameters;
import no.einnsyn.backend.entities.base.BaseService;
import no.einnsyn.backend.entities.base.models.BaseDTO;
import no.einnsyn.backend.entities.journalpost.JournalpostService;
import no.einnsyn.backend.entities.journalpost.models.Journalpost;
import no.einnsyn.backend.entities.moetemappe.MoetemappeService;
import no.einnsyn.backend.entities.moetemappe.models.Moetemappe;
import no.einnsyn.backend.entities.moetesak.MoetesakService;
import no.einnsyn.backend.entities.moetesak.models.Moetesak;
import no.einnsyn.backend.entities.saksmappe.SaksmappeService;
import no.einnsyn.backend.entities.saksmappe.models.Saksmappe;
import no.einnsyn.backend.utils.HashUtils;
import no.einnsyn.backend.utils.id.IdUtils;
import org.hibernate.Session;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

@Slf4j
@Service
public class SearchService {

  private final ElasticsearchClient esClient;
  private final JournalpostService journalpostService;
  private final SaksmappeService saksmappeService;
  private final MoetemappeService moetemappeService;
  private final MoetesakService moetesakService;
  private final SearchQueryService searchQueryService;
  private final HttpServletRequest request;
  private final EntityManager entityManager;

  @Value("${application.elasticsearch.index}")
  private String elasticsearchIndex;

  @Value("${application.defaultSearchResults:25}")
  private int defaultSearchLimit;

  @Value("${application.elasticsearch.trackTotalHits}")
  private int trackTotalHits;

  private static final String SORT_BY_SCORE = "score";

  // The boost is largest at the origin and decreases in both directions. We use the start of
  // tomorrow so that newer documents get a larger boost, including those published today.
  // This keeps the origin fixed across all pages fetched on the same day.
  private static final String RECENT_DOCUMENT_BOOST_STRING =
      """
      {
        "gauss": {
          "publisertDato": {
            "origin": "now+1d/d",
            "scale": "365d",
            "decay": 0.5
          }
        }
      }
      """;
  private static final FunctionScore RECENT_DOCUMENT_BOOST_FUNCTION =
      FunctionScore.of(f -> f.withJson(new StringReader(RECENT_DOCUMENT_BOOST_STRING)));

  /**
   * Elasticsearch search_type. Intended for tests to avoid shard-local IDF differences causing
   * flaky score ordering.
   */
  @Value("${application.elasticsearch.searchType:query_then_fetch}")
  private String defaultSearchType;

  public SearchService(
      ElasticsearchClient esClient,
      JournalpostService journalpostService,
      SaksmappeService saksmappeService,
      MoetemappeService moetemappeService,
      MoetesakService moetesakService,
      SearchQueryService searchQueryService,
      HttpServletRequest request,
      EntityManager entityManager) {
    this.esClient = esClient;
    this.journalpostService = journalpostService;
    this.saksmappeService = saksmappeService;
    this.moetemappeService = moetemappeService;
    this.moetesakService = moetesakService;
    this.searchQueryService = searchQueryService;
    this.request = request;
    this.entityManager = entityManager;
  }

  /**
   * Search for documents matching the given search parameters.
   *
   * @param searchParams the search parameters
   * @return a paginated list of matching documents
   * @throws EInnsynException if an error occurs during search
   */
  @Transactional(readOnly = true)
  public PaginatedList<BaseDTO> search(SearchParameters searchParams) throws EInnsynException {
    try {
      var esSearchRequest = getSearchRequest(searchParams);
      log.debug("search() request: {}", esSearchRequest.toString());
      var esResponse = esClient.search(esSearchRequest, Void.class);
      log.debug("search() response: {}", esResponse.toString());

      var response = new PaginatedList<BaseDTO>();
      var total = esResponse.hits().total();
      if (total != null) {
        response.setTotal(
            new PaginatedList.Total(total.value(), total.relation() == TotalHitsRelation.Gte));
      }

      // A score can drift between requests as the index changes, returning the cursor's document
      var responseList = esResponse.hits().hits();
      var searchAfter = esSearchRequest.searchAfter();
      if (!searchAfter.isEmpty()) {
        var cursorId = searchAfter.getLast().stringValue();
        responseList = responseList.stream().filter(hit -> !cursorId.equals(hit.id())).toList();
      }
      if (responseList.size() == 0) {
        return response;
      }

      var startingAfter = searchParams.getStartingAfter();
      var endingBefore = searchParams.getEndingBefore();
      var limit = searchParams.getLimit() != null ? searchParams.getLimit() : defaultSearchLimit;
      var hasNext = false;
      var hasPrevious = false;
      var uri = request.getRequestURI();
      var queryString = request.getQueryString();
      var uriBuilder = UriComponentsBuilder.fromUriString(uri).query(queryString);

      // If startingAfter, we have a previous page.
      if (startingAfter != null) {
        hasPrevious = true;
        if (responseList.size() > limit) {
          hasNext = true;
          responseList = responseList.subList(0, limit);
        }
      }

      // If ending before, we need to reverse the list
      else if (endingBefore != null) {
        hasNext = true;
        if (responseList.size() > limit) {
          hasPrevious = true;
          responseList = responseList.subList(0, limit);
        }
        responseList = responseList.reversed();
      }

      // If neither startingAfter nor endingBefore, but more results than limit, we have a next page
      else if (responseList.size() > limit) {
        hasNext = true;
        responseList = responseList.subList(0, limit);
      }

      if (hasNext) {
        var lastHit = responseList.getLast();
        var startingAfterParam = lastHit.sort().stream().map(FieldValue::_toJsonString).toList();
        uriBuilder.replaceQueryParam("endingBefore");
        uriBuilder.replaceQueryParam("startingAfter");
        uriBuilder.replaceQueryParam("startingAfter", startingAfterParam);
        response.setNext(uriBuilder.build().toString());
      }

      if (hasPrevious) {
        var firstHit = responseList.getFirst();
        var endingBeforeParam = firstHit.sort().stream().map(FieldValue::_toJsonString).toList();
        uriBuilder.replaceQueryParam("startingAfter");
        uriBuilder.replaceQueryParam("endingBefore", endingBeforeParam);
        response.setPrevious(uriBuilder.build().toString());
      }

      // Prepare paths to expand
      var expandPaths =
          searchParams.getExpand() != null
              ? new HashSet<String>(searchParams.getExpand())
              : new HashSet<String>();

      // Load the hits with one query per entity type, so the gets below are served from the
      // persistence context. The visibility filters apply as they do to a lookup by ID, so
      // deleted or hidden hits come back as null, and are skipped instead of queried again.
      var session = entityManager.unwrap(Session.class);
      var missingIds = new HashSet<String>();
      for (var entityClass :
          List.of(Journalpost.class, Saksmappe.class, Moetemappe.class, Moetesak.class)) {
        var ids =
            responseList.stream()
                .map(Hit::id)
                .filter(id -> entityClass.getSimpleName().equals(IdUtils.resolveEntity(id)))
                .toList();
        if (ids.isEmpty()) {
          continue;
        }
        var loaded = session.findMultiple(entityClass, ids);
        for (var i = 0; i < ids.size(); i++) {
          if (loaded.get(i) == null) {
            missingIds.add(ids.get(i));
          }
        }
      }

      // Loop through the hits and convert them to SearchResultItems
      var searchResultItemList =
          responseList.stream()
              .<BaseDTO>map(node -> {
                var id = node.id();
                var entity = IdUtils.resolveEntity(id);
                if (missingIds.contains(id)) {
                  log.warn("Found non-existing object in elasticsearch: {}", id);
                  return null;
                }

                // Create a query object for the expand paths
                var query = new GetParameters();
                query.setExpand(new ArrayList<String>(expandPaths));

                // Get the DTO object from the database
                try {
                  return switch (entity) {
                    case "Journalpost" -> journalpostService.get(id, query);
                    case "Saksmappe" -> saksmappeService.get(id, query);
                    case "Moetemappe" -> moetemappeService.get(id, query);
                    case "Moetesak" -> moetesakService.get(id, query);
                    case null, default -> {
                      log.warn("Found document in elasticsearch with unknown type: {}", id);
                      yield null;
                    }
                  };
                } catch (EInnsynException e) {
                  log.warn("Found non-existing object in elasticsearch: {}", id);
                  return null;
                }
              })
              .filter(Objects::nonNull)
              .toList();

      response.setItems(searchResultItemList);
      return response;
    } catch (ElasticsearchException e) {
      log.error(e.response().toString());
      throw new InternalServerErrorException("Elasticsearch error", e);
    } catch (IOException e) {
      throw new InternalServerErrorException("Elasticsearch IOException", e);
    }
  }

  SearchRequest getSearchRequest(SearchParameters searchParams)
      throws EInnsynException, IOException {
    var sortBy = searchParams.getSortBy() != null ? searchParams.getSortBy() : SORT_BY_SCORE;
    var sortByScore = isSortByScore(searchParams);
    var boolQuery = searchQueryService.getQueryBuilder(searchParams).build();
    var query =
        sortByScore
            ? FunctionScoreQuery.of(f ->
                    f.query(boolQuery._toQuery())
                        .boostMode(FunctionBoostMode.Multiply)
                        .functions(RECENT_DOCUMENT_BOOST_FUNCTION))
                ._toQuery()
            : boolQuery._toQuery();

    var searchRequestBuilder = new SearchRequest.Builder();

    // Add the query to our search source
    searchRequestBuilder.query(query);

    // If the request doesn't include a scoring query, sorting by score is meaningless (all docs
    // will get the same score). Fall back to publisertDato so results are ordered chronologically
    // rather than grouped by entity type (which happens with id sort due to entity prefixes).
    if (SORT_BY_SCORE.equals(sortBy) && !sortByScore) {
      sortBy = "publisertDato";
    }

    searchRequestBuilder.index(elasticsearchIndex);

    // Add searchAfter for pagination. Elasticsearch only supports searchAfter, so endingBefore
    // runs the query in reverse, and the result is reversed again when returned.
    var startingAfter = searchParams.getStartingAfter();
    var endingBefore = searchParams.getEndingBefore();
    var reversed = startingAfter == null && endingBefore != null;
    var cursor = reversed ? endingBefore : startingAfter;
    if (cursor != null) {
      searchRequestBuilder.searchAfter(
          cursor.size() == 1
              ? getAnchorSortValues(searchParams, query, sortBy, cursor.getFirst())
              : toCursorFieldValues(reversed ? "endingBefore" : "startingAfter", sortBy, cursor));
    }

    // Get one more than the limit to check if there are more results left to paginate, and after a
    // cursor one more still, since search() drops the cursor's own document if it comes back
    var size = searchParams.getLimit() != null ? searchParams.getLimit() : defaultSearchLimit;
    searchRequestBuilder.size(size + (cursor != null ? 2 : 1));

    addSort(searchRequestBuilder, query, sortBy, searchParams.getSortOrder(), reversed);

    // We only need the ID of each match, so don't fetch sources
    searchRequestBuilder.source(b -> b.fetch(false));

    // Exact up to the limit, a lower bound above it
    searchRequestBuilder.trackTotalHits(track -> track.count(trackTotalHits));

    return searchRequestBuilder.build();
  }

  /**
   * Sorts by sortBy, then by id. The anchor lookup sorts with this too, so the sort values it finds
   * are the ones the search itself compares.
   *
   * @param builder the search request builder
   * @param query the request's query, used to pin the shard copies when sorting by score
   * @param sortBy the property to sort by
   * @param sortOrder the requested sort order
   * @param reversed whether to sort in the opposite order, for endingBefore
   */
  private void addSort(
      SearchRequest.Builder builder,
      Query query,
      String sortBy,
      String sortOrder,
      boolean reversed) {
    // Add preference hash to hit the same shard
    if (SORT_BY_SCORE.equals(sortBy)) {
      builder.preference(hashQuery(query));
      if ("dfs_query_then_fetch".equals(defaultSearchType)) {
        builder.searchType(SearchType.DfsQueryThenFetch);
      }
    }

    if (reversed) {
      sortOrder = "desc".equalsIgnoreCase(sortOrder) ? "asc" : "desc";
    }

    // Documents without the sort field go last in the requested order. The reversed query used for
    // endingBefore must be the exact inverse, so there they go first.
    var missing = reversed ? "_first" : "_last";
    // It must also sort on the same value of a field that holds several.
    var mode = SortByMapper.resolveMode(sortBy);
    builder.sort(getSortOptions(sortBy, sortOrder, missing, mode));
    builder.sort(getSortOptions("id", sortOrder, missing, null));
  }

  /**
   * Looks up the sort values of an anchor, a cursor given as the id or slug of a single document.
   * The lookup runs the request's own query, so a document that is unknown, hidden from the caller
   * or outside the filters is not found, and the three can't be told apart.
   *
   * @param searchParams the search parameters
   * @param query the request's query
   * @param sortBy the property the result set is sorted by
   * @param anchor the id or slug of the document
   * @return the anchor's sort values, to use in searchAfter
   * @throws EInnsynException if the anchor is not found
   * @throws IOException if Elasticsearch can't be reached
   */
  private List<FieldValue> getAnchorSortValues(
      SearchParameters searchParams, Query query, String sortBy, String anchor)
      throws EInnsynException, IOException {
    var id = resolveAnchorId(anchor, searchParams.getEntity());
    if (id == null) {
      throw new BadRequestException("Anchor not found: " + anchor);
    }

    // A filter, so the anchor gets the same score as in the search itself
    var anchorQuery =
        BoolQuery.of(b -> b.must(query).filter(f -> f.term(t -> t.field("id").value(id))))
            ._toQuery();
    var builder =
        new SearchRequest.Builder()
            .index(elasticsearchIndex)
            .query(anchorQuery)
            .size(1)
            .source(s -> s.fetch(false))
            .trackTotalHits(t -> t.enabled(false));
    // The sort values as the forward query sees them, for endingBefore too
    addSort(builder, query, sortBy, searchParams.getSortOrder(), false);

    var hits = esClient.search(builder.build(), Void.class).hits().hits();
    if (hits.isEmpty()) {
      throw new BadRequestException("Anchor not found: " + anchor);
    }
    return hits.getFirst().sort();
  }

  /**
   * Resolves an anchor to a document id. A slug doesn't tell which entity it belongs to, so it is
   * looked up for each entity the request is filtered by, or for every searchable entity.
   *
   * @param anchor the id or slug of a document
   * @param entities the request's entity filter, or null
   * @return the document id, or null if no entity has the slug
   */
  private String resolveAnchorId(String anchor, List<String> entities) {
    var anchorEntity = IdUtils.resolveEntity(anchor);
    if (anchorEntity != null && SearchQueryService.allowedEntities.contains(anchorEntity)) {
      return anchor;
    }
    for (var entity : entities != null ? entities : SearchQueryService.allowedEntities) {
      BaseService<?, ?> service =
          switch (entity) {
            case "Journalpost" -> journalpostService;
            case "Saksmappe" -> saksmappeService;
            case "Moetemappe" -> moetemappeService;
            case "Moetesak" -> moetesakService;
            default -> null;
          };
      var id = service != null ? service.resolveId(anchor) : null;
      if (id != null) {
        return id;
      }
    }
    return null;
  }

  /**
   * Convert a pagination cursor of two values, the value of the sortBy property and the unique id,
   * to a list of Elasticsearch field values.
   *
   * @param name the name of the query parameter, used in the error message
   * @param sortBy the property the result set is sorted by
   * @param cursor the cursor to convert
   * @return the field values to use in searchAfter
   * @throws BadRequestException if the cursor value can't be converted to a field value
   */
  private List<FieldValue> toCursorFieldValues(String name, String sortBy, List<String> cursor)
      throws BadRequestException {
    var fieldValue = SortByMapper.toFieldValue(sortBy, cursor.get(0));
    if (fieldValue == null) {
      throw new BadRequestException("Invalid " + name + " value: " + cursor.get(0));
    }
    return List.of(fieldValue, FieldValue.of(cursor.get(1)));
  }

  private boolean isSortByScore(SearchParameters searchParams) {
    return SORT_BY_SCORE.equals(searchParams.getSortBy())
        && (StringUtils.hasText(searchParams.getQuery())
            || !CollectionUtils.isEmpty(searchParams.getKorrespondansepartNavn())
            || !CollectionUtils.isEmpty(searchParams.getTittel())
            || !CollectionUtils.isEmpty(searchParams.getSkjermingshjemmel()));
  }

  SortOptions getSortOptions(String sortBy, String sortOrder, String missing, SortMode mode) {
    var sort = SortByMapper.resolve(sortBy);
    var order = "desc".equalsIgnoreCase(sortOrder) ? SortOrder.Desc : SortOrder.Asc;
    return SortOptions.of(b ->
        b.field(f -> {
          f.field(sort);
          f.order(order);
          // .missing and .mode can't be added to built-in fields like _score
          if (sort != null && !sort.startsWith("_")) {
            f.missing(missing);
            f.mode(mode);
          }
          return f;
        }));
  }

  /**
   * Creates a hash of the query string to use as preference for consistent sorting.
   *
   * @param query the Elasticsearch query
   * @return hashed query string
   */
  private String hashQuery(Query query) {
    var jsonString = JsonpUtils.toJsonString(query, new JacksonJsonpMapper());
    try {
      return HashUtils.sha256Hex(jsonString);
    } catch (IllegalStateException e) {
      log.warn("SHA-256 algorithm not available, using query toString as preference", e);
      return query.toString();
    }
  }
}
