package no.einnsyn.backend.entities.enhetlink;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.reflect.TypeToken;
import java.lang.reflect.Type;
import java.util.List;
import no.einnsyn.backend.EinnsynControllerTestBase;
import no.einnsyn.backend.common.expandablefield.ExpandableField;
import no.einnsyn.backend.common.responses.models.PaginatedList;
import no.einnsyn.backend.entities.arkiv.models.ArkivDTO;
import no.einnsyn.backend.entities.arkivdel.models.ArkivdelDTO;
import no.einnsyn.backend.entities.base.models.BaseDTO;
import no.einnsyn.backend.entities.enhet.models.EnhetDTO;
import no.einnsyn.backend.entities.enhetlink.models.EnhetLinkDTO;
import no.einnsyn.backend.entities.journalpost.models.JournalpostDTO;
import no.einnsyn.backend.entities.saksmappe.models.SaksmappeDTO;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

/** journalenhet2 is the IKS (child), journalenhet one of its owners (parent). */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class EnhetLinkTest extends EinnsynControllerTestBase {

  private static final String APPROVED = "2020-01-01T00:00:00Z";

  private final Type searchType = new TypeToken<PaginatedList<BaseDTO>>() {}.getType();
  private final Type linkListType = new TypeToken<PaginatedList<EnhetLinkDTO>>() {}.getType();

  private EnhetDTO kommune;

  @BeforeAll
  void setup() throws Exception {
    kommune = createEnhet();
  }

  @AfterAll
  void teardown() throws Exception {
    deleteAdmin("/enhet/" + kommune.getId());
  }

  @AfterEach
  void clearLinks() throws Exception {
    for (var enhetId : List.of(journalenhetId, journalenhet2Id, kommune.getId())) {
      for (var link : listLinks("/enhet/" + enhetId + "/linkedParent", adminKey)) {
        deleteAdmin("/enhetLink/" + link.getId());
      }
    }
  }

  private EnhetDTO createEnhet() throws Exception {
    var enhetJSON = getEnhetJSON();
    enhetJSON.put("parent", rootEnhetId);
    enhetJSON.put("verified", true);
    var response = postAdmin("/enhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    return gson.fromJson(response.getBody(), EnhetDTO.class);
  }

  private EnhetLinkDTO requestParent(String parentId) throws Exception {
    var response =
        post(
            "/enhet/" + journalenhet2Id + "/linkedParent",
            new JSONObject().put("parent", parentId),
            journalenhet2Key);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    return gson.fromJson(response.getBody(), EnhetLinkDTO.class);
  }

  private List<EnhetLinkDTO> listLinks(String url, String key) throws Exception {
    var response = get(url, key);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    PaginatedList<EnhetLinkDTO> list = gson.fromJson(response.getBody(), linkListType);
    return list.getItems();
  }

  private static List<String> ids(List<ExpandableField<EnhetLinkDTO>> fields) {
    return fields == null ? List.of() : fields.stream().map(ExpandableField::getId).toList();
  }

  @Test
  void childRequestsAndParentApproves() throws Exception {
    var link = requestParent(journalenhetId);
    assertEquals(journalenhet2Id, link.getChild().getId());
    assertEquals(journalenhetId, link.getParent().getId());
    assertNotNull(link.getChildApproved());
    assertNull(link.getParentApproved());

    // As stored, since the database keeps fewer decimals than the clock
    var response = get("/enhetLink/" + link.getId(), journalenhet2Key);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    var stored = gson.fromJson(response.getBody(), EnhetLinkDTO.class);

    response =
        patch(
            "/enhetLink/" + link.getId(),
            new JSONObject().put("parentApproved", APPROVED),
            journalenhet2Key);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // The time of the request is stored, not the given value
    response =
        patch(
            "/enhetLink/" + link.getId(),
            new JSONObject().put("parentApproved", APPROVED),
            journalenhetKey);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    var approved = gson.fromJson(response.getBody(), EnhetLinkDTO.class);
    assertNotNull(approved.getParentApproved());
    assertFalse(approved.getParentApproved().startsWith("2020"));
    assertEquals(stored.getChildApproved(), approved.getChildApproved());

    response =
        patch(
            "/enhetLink/" + link.getId(),
            new JSONObject().put("parent", kommune.getId()),
            journalenhetKey);
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
  }

  @Test
  void parentApprovesByLinkingTheChild() throws Exception {
    var link = requestParent(journalenhetId);

    var response =
        post(
            "/enhet/" + journalenhetId + "/linkedChild",
            new JSONObject().put("child", journalenhet2Id),
            journalenhetKey);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var approved = gson.fromJson(response.getBody(), EnhetLinkDTO.class);
    assertEquals(link.getId(), approved.getId());
    assertNotNull(approved.getChildApproved());
    assertNotNull(approved.getParentApproved());

    assertEquals(link.getId(), requestParent(journalenhetId).getId());
  }

  @Test
  void adminApprovesBothSides() throws Exception {
    var response =
        postAdmin(
            "/enhet/" + journalenhet2Id + "/linkedParent",
            new JSONObject().put("parent", kommune.getId()));
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var link = gson.fromJson(response.getBody(), EnhetLinkDTO.class);
    assertNotNull(link.getChildApproved());
    assertNotNull(link.getParentApproved());
  }

  @Test
  void pendingLinksAreHiddenFromOthers() throws Exception {
    var link = requestParent(kommune.getId());

    assertEquals(
        List.of(link.getId()),
        listLinks("/enhet/" + journalenhet2Id + "/linkedParent", journalenhet2Key).stream()
            .map(EnhetLinkDTO::getId)
            .toList());
    assertEquals(1, listLinks("/enhet/" + kommune.getId() + "/linkedChild", adminKey).size());
    var response = getAdmin("/enhet/" + kommune.getId());
    assertEquals(
        List.of(link.getId()),
        ids(gson.fromJson(response.getBody(), EnhetDTO.class).getLinkedChild()));
    assertEquals(
        HttpStatus.OK, get("/enhetLink/" + link.getId(), journalenhet2Key).getStatusCode());

    assertTrue(listLinks("/enhet/" + kommune.getId() + "/linkedChild", journalenhetKey).isEmpty());
    response = getAnon("/enhet/" + kommune.getId());
    assertTrue(ids(gson.fromJson(response.getBody(), EnhetDTO.class).getLinkedChild()).isEmpty());
    assertEquals(
        HttpStatus.FORBIDDEN, get("/enhetLink/" + link.getId(), journalenhetKey).getStatusCode());

    response =
        patchAdmin("/enhetLink/" + link.getId(), new JSONObject().put("parentApproved", APPROVED));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(
        1, listLinks("/enhet/" + kommune.getId() + "/linkedChild", journalenhetKey).size());
    assertEquals(HttpStatus.OK, getAnon("/enhetLink/" + link.getId()).getStatusCode());

    assertEquals(HttpStatus.FORBIDDEN, get("/enhetLink", journalenhetKey).getStatusCode());
    assertEquals(HttpStatus.OK, getAdmin("/enhetLink").getStatusCode());
  }

  @Test
  void othersCannotLinkOrDelete() throws Exception {
    // journalenhet can act for neither journalenhet2 nor kommune
    var response =
        post(
            "/enhet/" + journalenhet2Id + "/linkedParent",
            new JSONObject().put("parent", kommune.getId()),
            journalenhetKey);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    var link = requestParent(kommune.getId());
    assertEquals(
        HttpStatus.FORBIDDEN,
        delete("/enhetLink/" + link.getId(), journalenhetKey).getStatusCode());
  }

  @Test
  void eitherSideCanDelete() throws Exception {
    var link = requestParent(journalenhetId);
    assertEquals(
        HttpStatus.OK, delete("/enhetLink/" + link.getId(), journalenhetKey).getStatusCode());

    link = requestParent(journalenhetId);
    assertEquals(
        HttpStatus.OK, delete("/enhetLink/" + link.getId(), journalenhet2Key).getStatusCode());
    assertTrue(listLinks("/enhet/" + journalenhet2Id + "/linkedParent", adminKey).isEmpty());
  }

  @Test
  void invalidLinksAreRejected() throws Exception {
    var response =
        postAdmin(
            "/enhet/" + journalenhet2Id + "/linkedParent",
            new JSONObject().put("parent", journalenhet2Id));
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());

    response =
        postAdmin(
            "/enhet/" + journalenhet2Id + "/linkedParent",
            new JSONObject().put("parent", "enh_0000000000000000000000000"));
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());

    // The path gives the child
    response =
        postAdmin(
            "/enhet/" + journalenhet2Id + "/linkedParent",
            new JSONObject().put("parent", kommune.getId()).put("child", journalenhetId));
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());

    // A link within the hierarchy would count the same documents twice
    var underenhetJSON = getEnhetJSON();
    underenhetJSON.put("parent", kommune.getId());
    response = postAdmin("/enhet", underenhetJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var underenhet = gson.fromJson(response.getBody(), EnhetDTO.class);
    response =
        postAdmin(
            "/enhet/" + underenhet.getId() + "/linkedParent",
            new JSONObject().put("parent", kommune.getId()));
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    response =
        postAdmin(
            "/enhet/" + kommune.getId() + "/linkedParent",
            new JSONObject().put("parent", underenhet.getId()));
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    deleteAdmin("/enhet/" + underenhet.getId());
  }

  @Test
  void deletingAnEnhetDeletesItsLinks() throws Exception {
    var temporary = createEnhet();
    var response =
        postAdmin(
            "/enhet/" + journalenhet2Id + "/linkedParent",
            new JSONObject().put("parent", temporary.getId()));
    var link = gson.fromJson(response.getBody(), EnhetLinkDTO.class);

    assertEquals(HttpStatus.OK, deleteAdmin("/enhet/" + temporary.getId()).getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, getAdmin("/enhetLink/" + link.getId()).getStatusCode());
  }

  @Test
  void searchFollowsApprovedLinksOnly() throws Exception {
    var response = post("/arkiv", getArkivJSON());
    var arkivDTO = gson.fromJson(response.getBody(), ArkivDTO.class);
    response = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    var arkivdelDTO = gson.fromJson(response.getBody(), ArkivdelDTO.class);
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", getSaksmappeJSON());
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);

    var journalpostJSON = getJournalpostJSON();
    journalpostJSON.put("journalenhet", journalenhet2Id);
    journalpostJSON.put("administrativEnhetObjekt", journalenhet2Id);
    response = postAdmin("/saksmappe/" + saksmappeDTO.getId() + "/journalpost", journalpostJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var journalpostId = gson.fromJson(response.getBody(), JournalpostDTO.class).getId();
    esClient.indices().refresh(r -> r.index(elasticsearchIndex));

    // Pending
    var link = requestParent(kommune.getId());
    assertFalse(searchIds(kommune.getId()).contains(journalpostId));

    // Approved
    response =
        patchAdmin("/enhetLink/" + link.getId(), new JSONObject().put("parentApproved", APPROVED));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertTrue(searchIds(kommune.getId()).contains(journalpostId));
    assertTrue(searchIds(kommune.getOrgnummer()).contains(journalpostId));
    assertFalse(searchIds(journalenhetId).contains(journalpostId));

    // Excluding kommune does not remove documents from its linked children
    assertTrue(excludeIds(kommune.getId()).contains(journalpostId));

    // Deleted
    deleteAdmin("/enhetLink/" + link.getId());
    assertFalse(searchIds(kommune.getId()).contains(journalpostId));

    assertEquals(HttpStatus.OK, deleteAdmin("/arkiv/" + arkivDTO.getId()).getStatusCode());
  }

  private List<String> searchIds(String administrativEnhet) throws Exception {
    return searchIdsFor("/search?administrativEnhet=" + administrativEnhet);
  }

  private List<String> excludeIds(String excludeAdministrativEnhet) throws Exception {
    return searchIdsFor("/search?limit=100&excludeAdministrativEnhet=" + excludeAdministrativEnhet);
  }

  private List<String> searchIdsFor(String url) throws Exception {
    var response = get(url);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    PaginatedList<BaseDTO> result = gson.fromJson(response.getBody(), searchType);
    return result.getItems().stream().map(BaseDTO::getId).toList();
  }
}
