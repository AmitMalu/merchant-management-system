package com.project2.ism.Service.Nixasoft;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.project2.ism.Model.Payout.PayoutBanks;
import com.project2.ism.Model.Payout.VendorBeneficiary;
import com.project2.ism.Model.Payout.VendorBeneficiary.Status;
import com.project2.ism.Repository.PayoutBankRepository;
import com.project2.ism.Repository.VendorBeneficiaryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** Registering beneficiaries, with a made-up Nixasoft and a list in place of the table. */
class NixasoftBeneficiaryServiceTest {

    private static final long VENDOR = 7L;

    private final NixasoftClient client = mock(NixasoftClient.class);
    private final VendorBeneficiaryRepository repository = mock(VendorBeneficiaryRepository.class);
    private final PayoutBankRepository banks = mock(PayoutBankRepository.class);
    private final List<VendorBeneficiary> table = new ArrayList<>();
    private final List<PayoutBanks> saved = new ArrayList<>();
    private final NixasoftBeneficiaryService service = new NixasoftBeneficiaryService(client, repository, banks);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        service.setVendorId(VENDOR);

        when(repository.findBanksNotRegistered(anyLong(), any(Pageable.class))).thenAnswer(call -> saved.stream()
                .filter(b -> table.stream().noneMatch(r -> r.getPayoutBankId().equals(b.getId())))
                .toList());
        when(repository.findTop20ByVendorIdAndStatusInAndNextCheckAtLessThanEqualOrderByNextCheckAtAsc(
                anyLong(), any(), any())).thenAnswer(call -> table.stream()
                .filter(r -> ((Collection<Status>) call.getArgument(1)).contains(r.getStatus()))
                .filter(r -> !r.getNextCheckAt().isAfter(call.getArgument(2)))
                .toList());
        when(repository.save(any(VendorBeneficiary.class))).thenAnswer(call -> {
            VendorBeneficiary row = call.getArgument(0);
            if (!table.contains(row)) {
                table.add(row);
            }
            return row;
        });
        doAnswer(call -> table.remove(call.<VendorBeneficiary>getArgument(0)))
                .when(repository).delete(any(VendorBeneficiary.class));
        when(banks.findById(anyLong())).thenAnswer(call -> saved.stream()
                .filter(b -> b.getId().equals(call.getArgument(0))).findFirst());
    }

    @Test
    void nothingHappensUntilTheVendorIsSetUp() {
        bank(5);
        service.setVendorId(0);

        service.run();

        assertTrue(table.isEmpty());
        verifyNoInteractions(client, repository);
    }

    @Test
    void aNewBankIsRegisteredWithTheHoldersDetails() {
        bank(5);
        registers(answer(200, "{'statuscode':'TXN','data':{'status':'PENDING FOR AUTH'}}"));

        service.run();

        ArgumentCaptor<NixasoftClient.Beneficiary> sent = ArgumentCaptor.forClass(NixasoftClient.Beneficiary.class);
        verify(client).registerBeneficiary(anyLong(), sent.capture());
        assertEquals("UTB5", sent.getValue().beneCode());
        assertEquals("ASHA RAO", sent.getValue().beneficiaryName(), "without the title and the double space");
        assertEquals("asha@example.test", sent.getValue().emailId());
        assertEquals("9876543210", sent.getValue().mobileNumber());
        assertEquals("HDFC0000001", sent.getValue().ifscCode());

        VendorBeneficiary row = table.get(0);
        assertEquals(Status.PENDING, row.getStatus());
        assertEquals("PENDING FOR AUTH", row.getVendorStatus());
        assertEquals("asha@example.test", row.getEmail());
        assertTrue(row.getNextCheckAt().isAfter(LocalDateTime.now()));
    }

    @Test
    void itIsActiveOnlyWhenTheySayActive() {
        VendorBeneficiary row = row(5, Status.PENDING);
        enquiry(answer(200, "{'statuscode':'TXN','data':{'status':'SOMETHING NEW'}}"));

        service.run();

        assertEquals(Status.PENDING, row.getStatus());
        assertEquals("SOMETHING NEW", row.getVendorStatus());

        due(row);
        enquiry(answer(200, "{'statuscode':'TXN','data':{'status':'ACTIVE'}}"));
        service.run();

        assertEquals(Status.ACTIVE, row.getStatus());
        assertNotNull(row.getActivatedAt());
        verify(client, never()).registerBeneficiary(anyLong(), any());
    }

    @Test
    void whenNothingCanBeSentItIsNotCountedAndTheRestWaits() {
        bank(5);
        bank(6);
        registers(NixasoftReply.notSent("no credentials"));

        service.run();

        assertEquals(Status.NOT_SENT, table.get(0).getStatus());
        assertEquals(0, table.get(0).getSends());
        verify(client, times(1)).registerBeneficiary(anyLong(), any());
    }

    @Test
    void afterATimeoutTheyAreAskedInsteadOfSentItAgain() {
        bank(5);
        registers(NixasoftReply.noAnswer(0, "timeout"));

        service.run();
        assertEquals(Status.UNKNOWN, table.get(0).getStatus());

        due(table.get(0));
        enquiry(answer(200, "{'statuscode':'TXN','data':{'status':'ACTIVE'}}"));
        service.run();

        assertEquals(Status.ACTIVE, table.get(0).getStatus());
        verify(client, times(1)).registerBeneficiary(anyLong(), any());
    }

    @Test
    void whenTheyDoNotHaveItItIsSentAgainButNotForever() {
        VendorBeneficiary row = row(5, Status.UNKNOWN);
        row.setSends(1);
        enquiry(answer(422, "{'statuscode':'ERR','message':'Beneficiary not found'}"));

        service.run();
        assertEquals(Status.NOT_SENT, row.getStatus());

        row.setStatus(Status.UNKNOWN);
        row.setSends(NixasoftBeneficiaryService.MAX_SENDS);
        due(row);
        service.run();
        assertEquals(Status.FAILED, row.getStatus());
    }

    @Test
    void aRefusalIsFinalOnlyWhenTheyDoNotHaveIt() {
        bank(5);
        registers(answer(422, "{'statuscode':'ERR','message':'Invalid IFSC'}"));
        enquiry(answer(422, "{'statuscode':'ERR','message':'Beneficiary not found'}"));

        service.run();

        assertEquals(Status.FAILED, table.get(0).getStatus());
        assertEquals("Invalid IFSC", table.get(0).getMessage());
    }

    @Test
    void aDuplicateRefusalPicksUpWhatTheyAlreadyHave() {
        bank(5);
        registers(answer(422, "{'statuscode':'ERR','message':'beneCode already exists'}"));
        enquiry(answer(200, "{'statuscode':'TXN','data':{'status':'ACTIVE'}}"));

        service.run();

        assertEquals(Status.ACTIVE, table.get(0).getStatus());
    }

    @Test
    void aProblemWithOurTokenNeverFailsABeneficiary() {
        bank(5);
        registers(answer(401, "{'statuscode':'ERR','message':'Invalid token'}"));

        service.run();

        assertEquals(Status.NOT_SENT, table.get(0).getStatus());
        assertEquals(0, table.get(0).getSends());
    }

    @Test
    void aRowLeftHalfSentIsAskedAboutNotSentAgain() {
        VendorBeneficiary row = row(5, Status.SENDING);
        enquiry(answer(200, "{'statuscode':'TXN','data':{'status':'PENDING FOR AUTH'}}"));

        service.run();

        assertEquals(Status.PENDING, row.getStatus());
        verify(client, never()).registerBeneficiary(anyLong(), any());
    }

    @Test
    void aDeletedBankIsDropped() {
        row(5, Status.PENDING);
        saved.clear();

        service.run();

        assertTrue(table.isEmpty());
        verifyNoInteractions(client);
    }

    // ----------------------------------------------------------------

    private PayoutBanks bank(long id) {
        PayoutBanks bank = new PayoutBanks("MERCHANT", 1L, "Mrs. ASHA  RAO", "HDFC Bank", "hdfc0000001",
                "Maharashtra", "1234567890");
        bank.setId(id);
        bank.setVerified(true);
        bank.setEmail("asha@example.test");
        bank.setMobileNumber("9876543210");
        Optional.of(bank).ifPresent(saved::add);
        return bank;
    }

    private VendorBeneficiary row(long bankId, Status status) {
        bank(bankId);
        VendorBeneficiary row = new VendorBeneficiary();
        row.setVendorId(VENDOR);
        row.setPayoutBankId(bankId);
        row.setBeneCode("UTB" + bankId);
        row.setEmail("asha@example.test");
        row.setStatus(status);
        due(row);
        table.add(row);
        return row;
    }

    private static void due(VendorBeneficiary row) {
        row.setNextCheckAt(LocalDateTime.now().minusSeconds(1));
    }

    private void registers(NixasoftReply reply) {
        when(client.registerBeneficiary(anyLong(), any())).thenReturn(reply);
    }

    private void enquiry(NixasoftReply reply) {
        when(client.enquireBeneficiary(anyLong(), any(), any())).thenReturn(reply);
    }

    private static NixasoftReply answer(int httpStatus, String json) {
        try {
            JsonNode body = new ObjectMapper().readTree(json.replace('\'', '"'));
            return NixasoftReply.answered(httpStatus, body);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
