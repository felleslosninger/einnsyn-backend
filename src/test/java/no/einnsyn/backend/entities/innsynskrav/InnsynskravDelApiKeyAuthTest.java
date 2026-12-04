package no.einnsyn.backend.entities.innsynskrav;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.reflect.TypeToken;
import java.util.List;
import no.einnsyn.backend.EinnsynControllerTestBase;
import no.einnsyn.backend.authentication.bruker.models.TokenResponse;
import no.einnsyn.backend.common.exceptions.models.AuthorizationException;
import no.einnsyn.backend.common.expandablefield.ExpandableField;
import no.einnsyn.backend.common.responses.models.PaginatedList;
import no.einnsyn.backend.entities.arkiv.models.ArkivDTO;
import no.einnsyn.backend.entities.arkivdel.models.ArkivdelDTO;
import no.einnsyn.backend.entities.bruker.models.Bruker;
import no.einnsyn.backend.entities.bruker.models.BrukerDTO;
import no.einnsyn.backend.entities.innsynskrav.models.InnsynskravDTO;
import no.einnsyn.backend.entities.innsynskravbestilling.models.InnsynskravBestillingDTO;
import no.einnsyn.backend.entities.journalpost.models.JournalpostDTO;
import no.einnsyn.backend.entities.saksmappe.models.SaksmappeDTO;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class InnsynskravApiKeyAuthTest extends EinnsynControllerTestBase {

  ArkivDTO arkivDTO;
  ArkivdelDTO arkivdelDTO;
  SaksmappeDTO saksmappeDTO;
  Bruker bruker1;
  String bruker1Token;
  Bruker bruker2;
  String bruker2Token;

  @BeforeAll
  void setUp() throws Exception {
    // Add Arkiv, Saksmappe with Journalposts
    var response = post("/arkiv", getArkivJSON());
    arkivDTO = gson.fromJson(response.getBody(), ArkivDTO.class);

    response = post("/arkiv/" + arkivDTO.getId() + "/arkivdel", getArkivdelJSON());
    arkivdelDTO = gson.fromJson(response.getBody(), ArkivdelDTO.class);

    var saksmappeJSON = getSaksmappeJSON();
    saksmappeJSON.put(
        "journalpost",
        new JSONArray()
            .put(getJournalpostJSON())
            .put(getJournalpostJSON())
            .put(getJournalpostJSON())
            .put(getJournalpostJSON())
            .put(getJournalpostJSON()));
    response = post("/arkivdel/" + arkivdelDTO.getId() + "/saksmappe", saksmappeJSON);
    saksmappeDTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);

    // Insert bruker1
    var bruker1JSON = getBrukerJSON();
    response = post("/bruker", bruker1JSON);
    var bruker1DTO = gson.fromJson(response.getBody(), BrukerDTO.class);
    bruker1 = brukerService.find(bruker1DTO.getId());

    // Activate bruker1
    response = patch("/bruker/" + bruker1.getId() + "/activate/" + bruker1.getSecret());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Get token for bruker1
    var tokenResponse = post("/auth/token", getLoginJSON(bruker1JSON));
    assertEquals(HttpStatus.OK, tokenResponse.getStatusCode());
    var tokenResponseDTO = gson.fromJson(tokenResponse.getBody(), TokenResponse.class);
    bruker1Token = tokenResponseDTO.getToken();

    // Add bruker2
    var bruker2JSON = getBrukerJSON();
    response = post("/bruker", bruker2JSON);
    var bruker2DTO = gson.fromJson(response.getBody(), BrukerDTO.class);
    bruker2 = brukerService.find(bruker2DTO.getId());

    // Activate bruker2
    response = patch("/bruker/" + bruker2.getId() + "/activate/" + bruker2.getSecret());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Get token for bruker2
    tokenResponse = post("/auth/token", getLoginJSON(bruker2JSON));
    assertEquals(HttpStatus.OK, tokenResponse.getStatusCode());
    tokenResponseDTO = gson.fromJson(tokenResponse.getBody(), TokenResponse.class);
    bruker2Token = tokenResponseDTO.getToken();
  }

  @AfterAll
  void tearDown() throws Exception {
    // Clean up
    assertEquals(HttpStatus.OK, delete("/arkiv/" + arkivDTO.getId()).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/bruker/" + bruker1.getId(), bruker1Token).getStatusCode());
    assertEquals(HttpStatus.OK, delete("/bruker/" + bruker2.getId(), bruker2Token).getStatusCode());

    // Make sure objects are deleted
    assertEquals(
        HttpStatus.UNAUTHORIZED, get("/bruker/" + bruker1.getId(), bruker1Token).getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, getAdmin("/bruker/" + bruker1.getId()).getStatusCode());
    assertEquals(
        HttpStatus.UNAUTHORIZED, get("/bruker/" + bruker2.getId(), bruker2Token).getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, getAdmin("/bruker/" + bruker2.getId()).getStatusCode());
    assertEquals(HttpStatus.NOT_FOUND, get("/arkiv/" + arkivDTO.getId()).getStatusCode());
  }

  @Test
  void testListInnsynskravByBruker() throws Exception {
    var innsynskravBestillingJSON = getInnsynskravBestillingJSON();
    var innsynskravJSON = getInnsynskravJSON();
    var journalpostList = getJournalpostList(saksmappeDTO.getId()).getItems();
    innsynskravJSON.put("journalpost", journalpostList.getFirst().getId());
    innsynskravBestillingJSON.put("innsynskrav", new JSONArray().put(innsynskravJSON));
    var response = post("/innsynskravBestilling", innsynskravBestillingJSON, bruker1Token);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var innsynskravBestillingDTO =
        gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);

    // Unauthorized cannot list by bruker, and is answered as if the Bruker did not exist
    response = get("/bruker/" + bruker1.getId() + "/innsynskrav");
    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());

    // Another user cannot list by bruker
    response = get("/bruker/" + bruker1.getId() + "/innsynskrav", bruker2Token);
    assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());

    // Authorized can list by bruker
    response = get("/bruker/" + bruker1.getId() + "/innsynskrav", bruker1Token);
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Admin can list by bruker
    response = getAdmin("/bruker/" + bruker1.getId() + "/innsynskrav");
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Clean up
    assertEquals(
        HttpStatus.OK,
        delete("/innsynskravBestilling/" + innsynskravBestillingDTO.getId(), bruker1Token)
            .getStatusCode());
    deleteInnsynskravFromBestilling(innsynskravBestillingDTO);
  }

  @Test
  void testListInnsynskravByInnsynskravBestilling() throws Exception {
    var innsynskravBestillingJSON = getInnsynskravBestillingJSON();
    var innsynskravJSON = getInnsynskravJSON();
    var journalpostList = getJournalpostList(saksmappeDTO.getId()).getItems();
    innsynskravJSON.put("journalpost", journalpostList.getFirst().getId());
    innsynskravBestillingJSON.put("innsynskrav", new JSONArray().put(innsynskravJSON));
    var response = post("/innsynskravBestilling", innsynskravBestillingJSON, bruker1Token);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var innsynskravBestillingDTO =
        gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);

    // Unauthorized cannot list by InnsynskravBestilling
    response =
        getAnon("/innsynskravBestilling/" + innsynskravBestillingDTO.getId() + "/innsynskrav");
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Owner of the saksmappe / journalpost cannot list by InnsynskravBestilling
    response = get("/innsynskravBestilling/" + innsynskravBestillingDTO.getId() + "/innsynskrav");
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Another user cannot list by InnsynskravBestilling
    response =
        get(
            "/innsynskravBestilling/" + innsynskravBestillingDTO.getId() + "/innsynskrav",
            bruker2Token);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Authorized can list by InnsynskravBestilling
    response =
        get(
            "/innsynskravBestilling/" + innsynskravBestillingDTO.getId() + "/innsynskrav",
            bruker1Token);
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Admin can list by InnsynskravBestilling
    response =
        getAdmin("/innsynskravBestilling/" + innsynskravBestillingDTO.getId() + "/innsynskrav");
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Clean up
    assertEquals(
        HttpStatus.OK,
        delete("/innsynskravBestilling/" + innsynskravBestillingDTO.getId(), bruker1Token)
            .getStatusCode());
    deleteInnsynskravFromBestilling(innsynskravBestillingDTO);
  }

  @Test
  void testListInnsynskravWithHiddenJournalpost() throws Exception {
    var visibleJournalpostId =
        getJournalpostList(saksmappeDTO.getId()).getItems().getFirst().getId();
    var hiddenJournalpostJSON = getJournalpostJSON();
    hiddenJournalpostJSON.put("journalenhet", journalenhet2Id);
    // The Enhet innsynskrav list goes by recipient, which otherwise comes from the Saksmappe
    hiddenJournalpostJSON.put("administrativEnhetObjekt", journalenhet2Id);
    var response =
        postAdmin("/saksmappe/" + saksmappeDTO.getId() + "/journalpost", hiddenJournalpostJSON);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var hiddenJournalpostId = gson.fromJson(response.getBody(), JournalpostDTO.class).getId();

    var innsynskravBestillingJSON = getInnsynskravBestillingJSON();
    innsynskravBestillingJSON.put(
        "innsynskrav",
        new JSONArray()
            .put(getInnsynskravJSON().put("journalpost", visibleJournalpostId))
            .put(getInnsynskravJSON().put("journalpost", hiddenJournalpostId)));
    response = post("/innsynskravBestilling", innsynskravBestillingJSON, bruker1Token);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var innsynskravBestillingDTO =
        gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);
    var type = new TypeToken<PaginatedList<InnsynskravDTO>>() {}.getType();

    var journalenhet2 = enhetRepository.findById(journalenhet2Id).orElseThrow();
    journalenhet2.setSkjult(true);
    enhetRepository.saveAndFlush(journalenhet2);
    try {
      // The Bruker still sees both Innsynskrav, but only the visible Journalpost is expanded
      response =
          get("/bruker/" + bruker1.getId() + "/innsynskrav?expand=journalpost", bruker1Token);
      assertEquals(HttpStatus.OK, response.getStatusCode(), response.getBody());
      PaginatedList<InnsynskravDTO> list = gson.fromJson(response.getBody(), type);
      assertEquals(2, list.getItems().size());
      assertJournalpostExpanded(list, visibleJournalpostId, true);
      assertJournalpostExpanded(list, hiddenJournalpostId, false);

      response =
          get(
              "/innsynskravBestilling/"
                  + innsynskravBestillingDTO.getId()
                  + "/innsynskrav?expand=journalpost",
              bruker1Token);
      assertEquals(HttpStatus.OK, response.getStatusCode(), response.getBody());
      list = gson.fromJson(response.getBody(), type);
      assertEquals(2, list.getItems().size());
      assertJournalpostExpanded(list, visibleJournalpostId, true);
      assertJournalpostExpanded(list, hiddenJournalpostId, false);

      response =
          get(
              "/innsynskravBestilling/"
                  + innsynskravBestillingDTO.getId()
                  + "?expand=innsynskrav.journalpost",
              bruker1Token);
      assertEquals(HttpStatus.OK, response.getStatusCode(), response.getBody());
      var expandedBestilling = gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);
      list =
          new PaginatedList<>(
              expandedBestilling.getInnsynskrav().stream()
                  .map(ExpandableField::getExpandedObject)
                  .toList());
      assertEquals(2, list.getItems().size());
      assertJournalpostExpanded(list, visibleJournalpostId, true);
      assertJournalpostExpanded(list, hiddenJournalpostId, false);
      var hiddenInnsynskravId =
          list.getItems().stream()
              .filter(i -> i.getJournalpost().getId().equals(hiddenJournalpostId))
              .findFirst()
              .orElseThrow()
              .getId();
      response = get("/innsynskrav/" + hiddenInnsynskravId + "?expand=journalpost", bruker1Token);
      assertEquals(HttpStatus.OK, response.getStatusCode(), response.getBody());
      var innsynskravDTO = gson.fromJson(response.getBody(), InnsynskravDTO.class);
      assertEquals(hiddenJournalpostId, innsynskravDTO.getJournalpost().getId());
      assertFalse(innsynskravDTO.getJournalpost().isExpanded());

      // The hidden Enhet and admins still see the Journalpost
      response =
          get("/enhet/" + journalenhet2Id + "/innsynskrav?expand=journalpost", journalenhet2Key);
      assertEquals(HttpStatus.OK, response.getStatusCode(), response.getBody());
      list = gson.fromJson(response.getBody(), type);
      assertJournalpostExpanded(list, hiddenJournalpostId, true);

      response = getAdmin("/bruker/" + bruker1.getId() + "/innsynskrav?expand=journalpost");
      assertEquals(HttpStatus.OK, response.getStatusCode(), response.getBody());
      list = gson.fromJson(response.getBody(), type);
      assertJournalpostExpanded(list, hiddenJournalpostId, true);
    } finally {
      journalenhet2 = enhetRepository.findById(journalenhet2Id).orElseThrow();
      journalenhet2.setSkjult(false);
      enhetRepository.saveAndFlush(journalenhet2);
      assertEquals(
          HttpStatus.OK,
          delete("/innsynskravBestilling/" + innsynskravBestillingDTO.getId(), bruker1Token)
              .getStatusCode());
      deleteInnsynskravFromBestilling(innsynskravBestillingDTO);
      assertEquals(
          HttpStatus.OK, deleteAdmin("/journalpost/" + hiddenJournalpostId).getStatusCode());
    }
  }

  private void assertJournalpostExpanded(
      PaginatedList<InnsynskravDTO> list, String journalpostId, boolean expanded) {
    var journalpost =
        list.getItems().stream()
            .map(InnsynskravDTO::getJournalpost)
            .filter(j -> j.getId().equals(journalpostId))
            .findFirst()
            .orElseThrow();
    assertEquals(expanded, journalpost.isExpanded());
  }

  @Test
  void testListInnsynskravByEnhet() throws Exception {
    // Unauthorized cannot list by enhet
    var response = getAnon("/enhet/" + journalenhetId + "/innsynskrav");
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Another user cannot list by enhet
    response = get("/enhet/" + journalenhetId + "/innsynskrav", bruker2Token);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Another enhet cannot list by enhet
    response = get("/enhet/" + journalenhetId + "/innsynskrav", journalenhet2Key);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Authorized can list by enhet
    response = get("/enhet/" + journalenhetId + "/innsynskrav");
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Admin can list by enhet
    response = getAdmin("/enhet/" + journalenhetId + "/innsynskrav");
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  @Test
  void testGetInnsynskrav() throws Exception {
    var innsynskravBestillingJSON = getInnsynskravBestillingJSON();
    var innsynskravJSON = getInnsynskravJSON();
    var journalpostList = getJournalpostList(saksmappeDTO.getId()).getItems();
    innsynskravJSON.put("journalpost", journalpostList.getFirst().getId());
    innsynskravBestillingJSON.put("innsynskrav", new JSONArray().put(innsynskravJSON));
    var response = post("/innsynskravBestilling", innsynskravBestillingJSON, bruker1Token);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var innsynskravBestillingDTO =
        gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);
    var innsynskravId = innsynskravBestillingDTO.getInnsynskrav().getFirst().getId();

    // Unauthorized cannot get
    response = getAnon("/innsynskrav/" + innsynskravId);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Another user cannot get
    response = get("/innsynskrav/" + innsynskravId, bruker2Token);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Owner of another Enhet cannot get
    response = get("/innsynskrav/" + innsynskravId, journalenhet2Key);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Authorized can get
    response = get("/innsynskrav/" + innsynskravId, bruker1Token);
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Owner of the Enhet can get
    response = get("/innsynskrav/" + innsynskravId);
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Admin can get
    response = getAdmin("/innsynskrav/" + innsynskravId);
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Clean up
    assertEquals(
        HttpStatus.OK,
        delete("/innsynskravBestilling/" + innsynskravBestillingDTO.getId(), bruker1Token)
            .getStatusCode());
    deleteInnsynskravFromBestilling(innsynskravBestillingDTO);
  }

  /** Helper that adds an InnsynskravBestilling with one Innsynskrav per given journalpost. */
  private InnsynskravBestillingDTO addInnsynskravBestilling(String token, String... journalpostIds)
      throws Exception {
    var innsynskravBestillingJSON = getInnsynskravBestillingJSON();
    var innsynskravArray = new JSONArray();
    for (var journalpostId : journalpostIds) {
      innsynskravArray.put(getInnsynskravJSON().put("journalpost", journalpostId));
    }
    innsynskravBestillingJSON.put("innsynskrav", innsynskravArray);
    var response =
        token == null
            ? postAnon("/innsynskravBestilling", innsynskravBestillingJSON)
            : post("/innsynskravBestilling", innsynskravBestillingJSON, token);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    return gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);
  }

  /** Bestillings are locked on creation. Unlock to test the unlocked authorization branches. */
  private void unlockInnsynskravBestilling(String id) {
    var innsynskravBestilling = innsynskravBestillingRepository.findById(id).orElseThrow();
    innsynskravBestilling.setLocked(false);
    innsynskravBestillingRepository.save(innsynskravBestilling);
  }

  @Test
  void testUpdateInnsynskrav() throws Exception {
    var journalpostList = getJournalpostList(saksmappeDTO.getId()).getItems();
    var innsynskravBestillingDTO =
        addInnsynskravBestilling(bruker1Token, journalpostList.getFirst().getId());
    var innsynskravId = innsynskravBestillingDTO.getInnsynskrav().getFirst().getId();

    // A sent (locked) InnsynskravBestilling is immutable, even for the owner
    var response = patch("/innsynskrav/" + innsynskravId, new JSONObject(), bruker1Token);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    unlockInnsynskravBestilling(innsynskravBestillingDTO.getId());

    // Unauthorized cannot update
    response = patchAnon("/innsynskrav/" + innsynskravId, new JSONObject());
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Another user cannot update
    response = patch("/innsynskrav/" + innsynskravId, new JSONObject(), bruker2Token);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Owner of the Enhet cannot update
    response = patch("/innsynskrav/" + innsynskravId, new JSONObject());
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // The owner can update
    response = patch("/innsynskrav/" + innsynskravId, new JSONObject(), bruker1Token);
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Admin can update
    response = patchAdmin("/innsynskrav/" + innsynskravId, new JSONObject());
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Clean up
    assertEquals(
        HttpStatus.OK,
        delete("/innsynskravBestilling/" + innsynskravBestillingDTO.getId(), bruker1Token)
            .getStatusCode());
    deleteInnsynskravFromBestilling(innsynskravBestillingDTO);
  }

  @Test
  void testDeleteInnsynskrav() throws Exception {
    var journalpostList = getJournalpostList(saksmappeDTO.getId()).getItems();
    var innsynskravBestillingDTO =
        addInnsynskravBestilling(
            bruker1Token,
            journalpostList.get(0).getId(),
            journalpostList.get(1).getId(),
            journalpostList.get(2).getId());
    var innsynskravIds =
        innsynskravBestillingDTO.getInnsynskrav().stream()
            .map(innsynskrav -> innsynskrav.getId())
            .toList();

    // Unauthorized cannot delete
    var response = deleteAnon("/innsynskrav/" + innsynskravIds.get(0));
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Another user cannot delete
    response = delete("/innsynskrav/" + innsynskravIds.get(0), bruker2Token);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // Owner of the Enhet cannot delete
    response = delete("/innsynskrav/" + innsynskravIds.get(0));
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());

    // The owner can delete
    response = delete("/innsynskrav/" + innsynskravIds.get(0), bruker1Token);
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Admin can delete
    response = deleteAdmin("/innsynskrav/" + innsynskravIds.get(1));
    assertEquals(HttpStatus.OK, response.getStatusCode());

    // Deleting the InnsynskravBestilling orphans the remaining Innsynskrav. Nobody but admin can
    // delete an orphaned Innsynskrav.
    response = delete("/innsynskravBestilling/" + innsynskravBestillingDTO.getId(), bruker1Token);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    response = delete("/innsynskrav/" + innsynskravIds.get(2), bruker1Token);
    assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
    response = deleteAdmin("/innsynskrav/" + innsynskravIds.get(2));
    assertEquals(HttpStatus.OK, response.getStatusCode());
  }

  /**
   * No endpoint adds Innsynskrav objects directly (they are created nested in an
   * InnsynskravBestilling), so the authorization rules for add are tested on the service.
   */
  @Test
  void testAddInnsynskravServiceAuthorization() throws Exception {
    // An InnsynskravBestilling is required
    var dto = new InnsynskravDTO();
    assertThrows(AuthorizationException.class, () -> innsynskravService.add(dto));

    // The InnsynskravBestilling must exist
    dto.setInnsynskravBestilling(new ExpandableField<>("ib_nonexistent"));
    assertThrows(AuthorizationException.class, () -> innsynskravService.add(dto));

    // Anonymous cannot add to a bestilling owned by a Bruker
    var journalpostList = getJournalpostList(saksmappeDTO.getId()).getItems();
    var ownedBestillingDTO =
        addInnsynskravBestilling(bruker1Token, journalpostList.getFirst().getId());
    unlockInnsynskravBestilling(ownedBestillingDTO.getId());
    dto.setInnsynskravBestilling(new ExpandableField<>(ownedBestillingDTO.getId()));
    assertThrows(AuthorizationException.class, () -> innsynskravService.add(dto));

    // Nobody can add to a sent (locked) anonymous bestilling
    var anonBestillingDTO = addInnsynskravBestilling(null, journalpostList.getFirst().getId());
    dto.setInnsynskravBestilling(new ExpandableField<>(anonBestillingDTO.getId()));
    assertThrows(AuthorizationException.class, () -> innsynskravService.add(dto));

    // Anybody can add to an unsent anonymous bestilling
    unlockInnsynskravBestilling(anonBestillingDTO.getId());
    dto.setJournalpost(new ExpandableField<>(journalpostList.get(1).getId()));
    var addedDTO = innsynskravService.add(dto);
    assertNotNull(addedDTO.getId());
    awaitSideEffects();

    // Clean up
    assertEquals(HttpStatus.OK, deleteAdmin("/innsynskrav/" + addedDTO.getId()).getStatusCode());
    assertEquals(
        HttpStatus.OK,
        delete("/innsynskravBestilling/" + ownedBestillingDTO.getId(), bruker1Token)
            .getStatusCode());
    deleteInnsynskravFromBestilling(ownedBestillingDTO);
    assertEquals(
        HttpStatus.OK,
        deleteAdmin("/innsynskravBestilling/" + anonBestillingDTO.getId()).getStatusCode());
    deleteInnsynskravFromBestilling(anonBestillingDTO);
  }

  @Test
  void testEnhetCannotExpandInnsynskravBestilling() throws Exception {
    // A Journalpost owned by another Enhet
    var response = post("/arkiv", getArkivJSON(), journalenhet2Key);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var arkiv2DTO = gson.fromJson(response.getBody(), ArkivDTO.class);
    response =
        post("/arkiv/" + arkiv2DTO.getId() + "/arkivdel", getArkivdelJSON(), journalenhet2Key);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var arkivdel2DTO = gson.fromJson(response.getBody(), ArkivdelDTO.class);
    var saksmappe2JSON = getSaksmappeJSON();
    saksmappe2JSON.put("journalpost", new JSONArray().put(getJournalpostJSON()));
    response =
        post("/arkivdel/" + arkivdel2DTO.getId() + "/saksmappe", saksmappe2JSON, journalenhet2Key);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var saksmappe2DTO = gson.fromJson(response.getBody(), SaksmappeDTO.class);

    // One order with an Innsynskrav to each Enhet
    var innsynskrav1JSON = getInnsynskravJSON();
    innsynskrav1JSON.put(
        "journalpost", getJournalpostList(saksmappeDTO.getId()).getItems().getFirst().getId());
    var innsynskrav2JSON = getInnsynskravJSON();
    innsynskrav2JSON.put(
        "journalpost", getJournalpostList(saksmappe2DTO.getId()).getItems().getFirst().getId());
    var innsynskravBestillingJSON = getInnsynskravBestillingJSON();
    innsynskravBestillingJSON.put(
        "innsynskrav", new JSONArray().put(innsynskrav1JSON).put(innsynskrav2JSON));
    response = post("/innsynskravBestilling", innsynskravBestillingJSON, bruker1Token);
    assertEquals(HttpStatus.CREATED, response.getStatusCode());
    var innsynskravBestillingDTO =
        gson.fromJson(response.getBody(), InnsynskravBestillingDTO.class);
    var innsynskravId =
        innsynskravBestillingDTO.getInnsynskrav().stream()
            .map(field -> field.getExpandedObject())
            .filter(innsynskrav -> journalenhetId.equals(innsynskrav.getEnhet().getId()))
            .findFirst()
            .orElseThrow()
            .getId();
    var expand = "?expand=innsynskravBestilling.innsynskrav";

    // The receiving Enhet can get its Innsynskrav, but not expand the order it belongs to. That
    // would expose the Innsynskrav sent to other Enhets.
    response = get("/innsynskrav/" + innsynskravId + expand);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    var innsynskravDTO = gson.fromJson(response.getBody(), InnsynskravDTO.class);
    assertEquals(
        innsynskravBestillingDTO.getId(), innsynskravDTO.getInnsynskravBestilling().getId());
    assertFalse(innsynskravDTO.getInnsynskravBestilling().isExpanded());

    // Neither through the list endpoint
    response = get("/enhet/" + journalenhetId + "/innsynskrav" + expand);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    var type = new TypeToken<PaginatedList<InnsynskravDTO>>() {}.getType();
    PaginatedList<InnsynskravDTO> resultList = gson.fromJson(response.getBody(), type);
    assertFalse(resultList.getItems().isEmpty());
    for (var item : resultList.getItems()) {
      assertFalse(item.getInnsynskravBestilling().isExpanded());
    }

    // The owner can
    response = get("/innsynskrav/" + innsynskravId + expand, bruker1Token);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    innsynskravDTO = gson.fromJson(response.getBody(), InnsynskravDTO.class);
    assertTrue(innsynskravDTO.getInnsynskravBestilling().isExpanded());
    assertEquals(
        2, innsynskravDTO.getInnsynskravBestilling().getExpandedObject().getInnsynskrav().size());

    // Admin can
    response = getAdmin("/innsynskrav/" + innsynskravId + expand);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    innsynskravDTO = gson.fromJson(response.getBody(), InnsynskravDTO.class);
    assertTrue(innsynskravDTO.getInnsynskravBestilling().isExpanded());

    // Clean up
    assertEquals(
        HttpStatus.OK,
        delete("/innsynskravBestilling/" + innsynskravBestillingDTO.getId(), bruker1Token)
            .getStatusCode());
    deleteInnsynskravFromBestilling(innsynskravBestillingDTO);
    assertEquals(
        HttpStatus.OK, delete("/arkiv/" + arkiv2DTO.getId(), journalenhet2Key).getStatusCode());
  }

  @Test
  void testJournalpostShowsOwnInnsynskrav() throws Exception {
    var journalpostList = getJournalpostList(saksmappeDTO.getId()).getItems();
    var orderedId = journalpostList.getFirst().getId();
    var bestilling1DTO = addInnsynskravBestilling(bruker1Token, orderedId);
    var bestilling2DTO = addInnsynskravBestilling(bruker2Token, orderedId);
    var innsynskrav1Id = bestilling1DTO.getInnsynskrav().getFirst().getId();
    var innsynskrav2Id = bestilling2DTO.getInnsynskrav().getFirst().getId();
    esClient.indices().refresh(r -> r.index(elasticsearchIndex));
    var listType = new TypeToken<PaginatedList<JournalpostDTO>>() {}.getType();

    // Search: only the ordered journalpost has an innsynskrav, and only the user's own
    var response =
        get("/search?entity=Journalpost&saksmappe=" + saksmappeDTO.getId(), bruker1Token);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    PaginatedList<JournalpostDTO> searchResult = gson.fromJson(response.getBody(), listType);
    assertEquals(journalpostList.size(), searchResult.getItems().size());
    for (var journalpostDTO : searchResult.getItems()) {
      var expected = journalpostDTO.getId().equals(orderedId) ? List.of(innsynskrav1Id) : List.of();
      assertEquals(expected, getInnsynskravIds(journalpostDTO));
    }

    // List
    response = get("/saksmappe/" + saksmappeDTO.getId() + "/journalpost", bruker2Token);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    PaginatedList<JournalpostDTO> listResult = gson.fromJson(response.getBody(), listType);
    for (var journalpostDTO : listResult.getItems()) {
      var expected = journalpostDTO.getId().equals(orderedId) ? List.of(innsynskrav2Id) : List.of();
      assertEquals(expected, getInnsynskravIds(journalpostDTO));
    }

    // Get, with expand
    response = get("/journalpost/" + orderedId + "?expand=innsynskrav", bruker1Token);
    assertEquals(HttpStatus.OK, response.getStatusCode());
    var journalpostDTO = gson.fromJson(response.getBody(), JournalpostDTO.class);
    var innsynskravDTO = journalpostDTO.getInnsynskrav().getFirst().getExpandedObject();
    assertEquals(innsynskrav1Id, innsynskravDTO.getId());
    assertEquals(orderedId, innsynskravDTO.getJournalpost().getId());

    // Not set for anonymous users or Enhets
    response = getAnon("/journalpost/" + orderedId);
    assertNull(gson.fromJson(response.getBody(), JournalpostDTO.class).getInnsynskrav());
    response = get("/journalpost/" + orderedId);
    assertNull(gson.fromJson(response.getBody(), JournalpostDTO.class).getInnsynskrav());

    deleteInnsynskravFromBestilling(bestilling1DTO);
    deleteInnsynskravFromBestilling(bestilling2DTO);
    assertEquals(
        HttpStatus.OK,
        delete("/innsynskravBestilling/" + bestilling1DTO.getId(), bruker1Token).getStatusCode());
    assertEquals(
        HttpStatus.OK,
        delete("/innsynskravBestilling/" + bestilling2DTO.getId(), bruker2Token).getStatusCode());
  }

  private List<String> getInnsynskravIds(JournalpostDTO journalpostDTO) {
    return journalpostDTO.getInnsynskrav().stream().map(ExpandableField::getId).toList();
  }
}
