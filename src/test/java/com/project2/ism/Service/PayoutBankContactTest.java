package com.project2.ism.Service;

import com.project2.ism.DTO.PayoutDTO.VerifyAndAddBankRequest;
import com.project2.ism.Model.Payout.PayoutBanks;
import com.project2.ism.Model.Payout.VendorBeneficiary;
import com.project2.ism.Repository.PayoutBankRepository;
import com.project2.ism.Repository.VendorBeneficiaryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** The account holder's email and mobile on a saved bank. */
class PayoutBankContactTest {

    @Mock
    private PayoutBankRepository banks;
    @Mock
    private VerificationService verificationService;
    @Mock
    private VendorBeneficiaryRepository registrations;
    @InjectMocks
    private PayoutBankService service;

    private final PayoutBanks bank = new PayoutBanks();

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        when(banks.findById(5L)).thenReturn(Optional.of(bank));
        when(banks.save(any(PayoutBanks.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void aNewBankNeedsBothAndNothingIsVerifiedWithoutThem() {
        VerifyAndAddBankRequest request = new VerifyAndAddBankRequest();
        request.setCustomerType("MERCHANT");
        request.setIfscCode("HDFC0000001");
        request.setAccountNumber("1234567890");
        request.setBankHolderName("Asha Rao");
        request.setBankName("HDFC Bank");
        request.setEmail("asha@example.test");

        Exception refused = assertThrows(IllegalArgumentException.class, () -> service.verifyAndAddBank(1L, request));

        assertTrue(refused.getMessage().contains("mobile"));
        verifyNoInteractions(verificationService);       // the verification costs money
        verify(banks, never()).save(any());
    }

    @Test
    void wrongLookingValuesAreRefused() {
        for (String email : new String[]{null, "", "asha", "asha@", "a b@example.test"}) {
            assertThrows(IllegalArgumentException.class, () -> service.updateContact(5L, email, "9876543210"));
        }
        for (String mobile : new String[]{null, "", "12345", "1234567890", "98765432101"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.updateContact(5L, "asha@example.test", mobile));
        }
        verify(banks, never()).save(any());
    }

    @Test
    void theyAreSavedOnAnOldBank() throws Exception {
        PayoutBanks updated = service.updateContact(5L, " asha@example.test ", " 9876543210 ");

        assertEquals("asha@example.test", updated.getEmail());
        assertEquals("9876543210", updated.getMobileNumber());
    }

    @Test
    void theyCannotChangeOnceAVendorHasThem() {
        for (VendorBeneficiary.Status status : new VendorBeneficiary.Status[]{VendorBeneficiary.Status.SENDING,
                VendorBeneficiary.Status.UNKNOWN, VendorBeneficiary.Status.PENDING,
                VendorBeneficiary.Status.ACTIVE}) {
            when(registrations.findByPayoutBankId(5L)).thenReturn(List.of(registration(status)));

            assertThrows(IllegalStateException.class,
                    () -> service.updateContact(5L, "asha@example.test", "9876543210"), status.name());
        }
        verify(banks, never()).save(any());
    }

    @Test
    void aRefusedRegistrationStartsAgainWithTheNewOnes() throws Exception {
        List<VendorBeneficiary> refused = List.of(registration(VendorBeneficiary.Status.FAILED));
        when(registrations.findByPayoutBankId(5L)).thenReturn(refused);

        service.updateContact(5L, "asha@example.test", "9876543210");

        verify(registrations).deleteAll(refused);
        verify(banks).save(bank);
    }

    private static VendorBeneficiary registration(VendorBeneficiary.Status status) {
        VendorBeneficiary registration = new VendorBeneficiary();
        registration.setStatus(status);
        return registration;
    }
}
