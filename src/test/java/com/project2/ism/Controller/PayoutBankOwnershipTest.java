package com.project2.ism.Controller;

import com.project2.ism.DTO.PayoutDTO.TransferRequest;
import com.project2.ism.DTO.PayoutDTO.VerifyAndAddBankRequest;
import com.project2.ism.Model.Payout.PayoutBanks;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Repository.FranchiseRepository;
import com.project2.ism.Repository.MerchantRepository;
import com.project2.ism.Repository.PayoutBankRepository;
import com.project2.ism.Service.CallerIdentityService;
import com.project2.ism.Service.PayoutBankService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** A saved bank account can be seen and changed only by the merchant or franchise it belongs to. */
class PayoutBankOwnershipTest {

    private final PayoutBankService service = mock(PayoutBankService.class);
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final PayoutBankRepository banks = mock(PayoutBankRepository.class);
    private final PayoutBankController controller = new PayoutBankController(service,
            new CallerIdentityService(merchants, mock(FranchiseRepository.class), banks));

    @BeforeEach
    void setUp() {
        Merchant merchant = mock(Merchant.class);
        when(merchant.getId()).thenReturn(1L);
        when(merchants.findByContactPerson_Email("own@example.test")).thenReturn(Optional.of(merchant));
        // bank 5 is merchant 1's, bank 9 is merchant 2's
        when(banks.findById(5L)).thenReturn(Optional.of(bank(1L)));
        when(banks.findById(9L)).thenReturn(Optional.of(bank(2L)));
        login("own@example.test", "ROLE_MERCHANT");
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void theOwnerCanListAddAndDelete() throws Exception {
        controller.getBanks(1L, "merchant");
        controller.verifyAndAddBank(1L, addRequest("merchant"));
        controller.deleteBank(5L);

        verify(service).getBanksByCustomer("merchant", 1L);
        verify(service).verifyAndAddBank(any(), any());
        verify(service).deleteBank(5L);
    }

    @Test
    void someoneElsesAccountIsRefused_andNothingIsTouched() {
        refused(() -> controller.getBanks(2L, "merchant"));
        refused(() -> controller.getBanks(1L, "franchise"));
        refused(() -> controller.verifyAndAddBank(2L, addRequest("merchant")));
        refused(() -> controller.verifyAndAddBank(1L, addRequest(null)));
        refused(() -> controller.deleteBank(9L));
        refused(() -> controller.updateContact(9L, java.util.Map.of()));
        refused(() -> controller.initiateTransfer(transfer(9L)));

        verifyNoInteractions(service);
    }

    @Test
    void anAdminMayViewTheListButNotChangeIt() {
        login("admin@example.test", "ROLE_ADMIN");

        controller.getBanks(2L, "merchant");
        refused(() -> controller.verifyAndAddBank(2L, addRequest("merchant")));
        refused(() -> controller.deleteBank(9L));

        verify(service).getBanksByCustomer("merchant", 2L);
        verifyNoMoreInteractions(service);
    }

    // ----------------------------------------------------------------

    private static void refused(Executable call) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, call);
        assertEquals(403, e.getStatusCode().value());
    }

    private static void login(String email, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                email, "n/a", List.of(new SimpleGrantedAuthority(role))));
    }

    private static PayoutBanks bank(Long merchantId) {
        return new PayoutBanks("merchant", merchantId, "Asha Rao", "HDFC Bank", "HDFC0000001", "Maharashtra",
                "1234567890");
    }

    private static VerifyAndAddBankRequest addRequest(String customerType) {
        VerifyAndAddBankRequest request = new VerifyAndAddBankRequest();
        request.setCustomerType(customerType);
        return request;
    }

    private static TransferRequest transfer(Long bankId) {
        TransferRequest request = new TransferRequest();
        request.setBankId(bankId);
        return request;
    }
}
