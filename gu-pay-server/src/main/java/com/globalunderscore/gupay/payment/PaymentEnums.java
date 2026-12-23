package com.globalunderscore.gupay.payment;

/** Small closed vocabularies of the payment domain. */
public final class PaymentEnums {

    private PaymentEnums() {
    }

    /** Why the money is collected; decides the flow and who owns the money. */
    public enum Purpose {
        GU_SUBSCRIPTION(Flow.GU_COLLECTION),
        GU_SOFTWARE_PURCHASE(Flow.GU_COLLECTION),
        CLIENT_CHECKOUT(Flow.CLIENT_COLLECTION);

        private final Flow flow;

        Purpose(Flow flow) {
            this.flow = flow;
        }

        public Flow flow() {
            return flow;
        }
    }

    /**
     * Money flows of the specification. Only GU_COLLECTION and REFUND are implemented in phase 1; the others exist
     * so capabilities and accounts can be modelled, and are refused by {@link #isImplemented()}.
     */
    public enum Flow {
        GU_COLLECTION(true),
        CLIENT_COLLECTION(false),
        CLIENT_PAYOUT(false),
        REFUND(true);

        private final boolean implemented;

        Flow(boolean implemented) {
            this.implemented = implemented;
        }

        public boolean isImplemented() {
            return implemented;
        }
    }

    public enum Method {
        MOBILE_MONEY,
        CARD
    }

    public enum Provider {
        PAWAPAY,
        /** Phase 4: no adapter in this version. */
        STRIPE,
        /** Development only: behaves like an asynchronous mobile-money provider. */
        SIMULATOR
    }

    public enum MerchantRelationship {
        GU_OWNED,
        SUB_MERCHANT
    }
}
