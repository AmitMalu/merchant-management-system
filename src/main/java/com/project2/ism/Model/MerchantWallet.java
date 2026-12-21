package com.project2.ism.Model;

import com.project2.ism.Model.Users.Merchant;
import jakarta.persistence.*;

@Entity
public class MerchantWallet extends WalletBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "merchant_id",nullable = false)
    private Merchant merchant;

    /**
     * Money the merchant cannot withdraw or spend because of open chargeback cases. It is separate from the lien
     * (cutOfAmount), which an admin types in Merchant Settings and which would overwrite this value. Nullable in the
     * database so the column can be added to existing rows; read it through getDisputeHoldAmount(), which never
     * returns null.
     */
    @Column(name = "dispute_hold_amount", precision = 38, scale = 2)
    private java.math.BigDecimal disputeHoldAmount;

    public MerchantWallet() {
    }

    public java.math.BigDecimal getDisputeHoldAmount() {
        return disputeHoldAmount == null ? java.math.BigDecimal.ZERO : disputeHoldAmount;
    }

    public void setDisputeHoldAmount(java.math.BigDecimal disputeHoldAmount) {
        this.disputeHoldAmount = disputeHoldAmount;
    }

    public Merchant getMerchant() {
        return merchant;
    }

    public void setMerchant(Merchant merchant) {
        this.merchant = merchant;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

}
