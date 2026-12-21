package com.project2.ism.Model.Chargeback;

/** How a case ended. CANCELLED is a case opened by mistake: the lien is released and no money moves. */
public enum ChargebackResolution {
    WON, LOST, CANCELLED
}
