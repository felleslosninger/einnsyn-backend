package no.einnsyn.backend.entities.enhet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import no.einnsyn.backend.entities.journalpost.models.JournalpostDTO;
import no.einnsyn.backend.entities.saksmappe.models.SaksmappeDTO;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class LinkedToEnhetTest extends EinnsynControllerTestBase {

  private final Type searchType = new TypeToken<PaginatedList<BaseDTO>>() {}.getType();

  // Two municipalities an intermunicipal company can link to
  private EnhetDTO kommuneA;
  private EnhetDTO kommuneB;

  @BeforeAll
  void setup() throws Exception {
    kommuneA = createEnhet(true);
    kommuneB = createEnhet(true);
  }

  @AfterAll
  void teardown() throws Exception {
    deleteAdmin("/enhet/" + kommuneA.getId());
    deleteAdmin("/enhet/" + kommuneB.getId());
  }

  // journalenhet2 plays the intermunicipal company, and is shared with other tests
  @AfterEach
  void clearLinks() throws Exception {
    patchAdmin("/enhet/" + journalenhet2Id, new JSONObject().put("linkedToEnhet", new JSONArray()));
  }

  private EnhetDTO createEnhet(boolean verified) throws Exception {
    var enhetJSON = getEnhetJSON();
    enhetJSON.put("parent", rootEnhetId);
    enhetJSON.put("verified", verified);
    var response = postAdmin("/enhet", enhetJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    return gson.fromJson(response.getBody(), EnhetDTO.class);
  }

  private EnhetDTO linkJournalenhet2(Object... linked) throws Exception {
    var response =
        patchAdmin(
            "/enhet/" + journalenhet2Id,
            new JSONObject().put("linkedToEnhet", new JSONArray(List.of(linked))));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    return gson.fromJson(response.getBody(), EnhetDTO.class);
  }

  private static List<String> ids(List<ExpandableField<EnhetDTO>> fields) {
    return fields == null ? List.of() : fields.stream().map(ExpandableField::getId).toList();
  }

  @Test
  void linksByIdAndOrgnummerWithoutDuplicates() throws Exception {
    // kommuneA twice, once by ID and once by orgnummer
    var enhetDTO =
        linkJournalenhet2(kommuneA.getId(), kommuneB.getOrgnummer(), kommuneA.getOrgnummer());
    assertEquals(List.of(kommuneA.getId(), kommuneB.getId()), ids(enhetDTO.getLinkedToEnhet()));

    // Expanding gives the name of the linked Enhet
    var response = getAdmin("/enhet/" + journalenhet2Id + "?expand=linkedToEnhet");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);
    assertEquals(
        kommuneA.getNavn(), enhetDTO.getLinkedToEnhet().getFirst().getExpandedObject().getNavn());
  }

  @Test
  void patchKeepsReplacesOrClearsLinks() throws Exception {
    linkJournalenhet2(kommuneA.getId());

    // Leaving the field out keeps the links
    var response =
        patchAdmin("/enhet/" + journalenhet2Id, new JSONObject().put("kontaktpunktTelefon", "1"));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    var enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);
    assertEquals(List.of(kommuneA.getId()), ids(enhetDTO.getLinkedToEnhet()));

    // A new list replaces the old one
    enhetDTO = linkJournalenhet2(kommuneB.getId());
    assertEquals(List.of(kommuneB.getId()), ids(enhetDTO.getLinkedToEnhet()));

    // An empty list removes all links
    enhetDTO = linkJournalenhet2();
    assertTrue(ids(enhetDTO.getLinkedToEnhet()).isEmpty());
  }

  @Test
  void unknownOrSelfIsRejected() throws Exception {
    for (var invalid : List.of("enhet_0000000000000000000000000", "999999998", journalenhet2Id)) {
      var response =
          patchAdmin(
              "/enhet/" + journalenhet2Id,
              new JSONObject().put("linkedToEnhet", new JSONArray(List.of(invalid))));
      assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode(), invalid);
    }
  }

  @Test
  void unverifiedLinkIsHiddenFromOthers() throws Exception {
    var unverified = createEnhet(false);
    linkJournalenhet2(unverified.getId());

    var response = getAdmin("/enhet/" + journalenhet2Id);
    var enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);
    assertEquals(List.of(unverified.getId()), ids(enhetDTO.getLinkedToEnhet()));

    response = getAnon("/enhet/" + journalenhet2Id);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);
    assertTrue(ids(enhetDTO.getLinkedToEnhet()).isEmpty());

    linkJournalenhet2();
    assertEquals(HttpStatus.OK, deleteAdmin("/enhet/" + unverified.getId()).getStatusCode());
  }

  @Test
  void deletingLinkedEnhetRemovesLink() throws Exception {
    var temporary = createEnhet(true);
    linkJournalenhet2(kommuneA.getId(), temporary.getId());

    assertEquals(HttpStatus.OK, deleteAdmin("/enhet/" + temporary.getId()).getStatusCode());

    var response = getAdmin("/enhet/" + journalenhet2Id);
    var enhetDTO = gson.fromJson(response.getBody(), EnhetDTO.class);
    assertEquals(List.of(kommuneA.getId()), ids(enhetDTO.getLinkedToEnhet()));
  }

  /**
   * A search filtered on a municipality also returns documents from an Enhet that links to it, like
   * an intermunicipal company and its owners.
   */
  @Test
  void searchOnLinkedEnhetFindsDocumentsFromLinkingEnhet() throws Exception {
    var response = post("/arkiv", getArkivJSON());
    var arkivDTO = gson.fromJson(response.getBody(), ArkivDTO.class);
    response = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    var arkivdelDTO = gson.fromJson(response.getBody(), ArkivdelDTO.class);
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", getSaksmappeJSON());
    var saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);

    // A Journalpost published by journalenhet2
    var journalpostJSON = getJournalpostJSON();
    journalpostJSON.put("journalenhet", journalenhet2Id);
    journalpostJSON.put("administrativEnhetObjekt", journalenhet2Id);
    response = postAdmin("/saksmappe/" + saksmappeDTO.getId() + "/journalpost", journalpostJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var journalpostDTO = gson.fromJson(response.getBody(), JournalpostDTO.class);
    esClient.indices().refresh(r -> r.index(elasticsearchIndex));

    // Not linked yet: no hits on kommuneA
    assertFalse(searchIds(kommuneA.getId()).contains(journalpostDTO.getId()));

    // Linked: hits on kommuneA, by ID and by orgnummer, but not on kommuneB
    linkJournalenhet2(kommuneA.getId());
    assertTrue(searchIds(kommuneA.getId()).contains(journalpostDTO.getId()));
    assertTrue(searchIds(kommuneA.getOrgnummer()).contains(journalpostDTO.getId()));
    assertFalse(searchIds(kommuneB.getId()).contains(journalpostDTO.getId()));

    // Excluding kommuneA removes exactly what filtering on it matches, also from the linking Enhet
    assertFalse(excludeIds(kommuneA.getId()).contains(journalpostDTO.getId()));
    assertTrue(excludeIds(kommuneB.getId()).contains(journalpostDTO.getId()));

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
