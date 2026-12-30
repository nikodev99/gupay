/** Texts of the checkout (French first; the payer base is French-speaking). */

export const t = {
    title: 'Paiement sécurisé',
    payTo: 'Paiement à',
    reference: 'Référence',
    chooseMethod: 'Choisissez votre moyen de paiement',
    phoneLabel: 'Numéro Mobile Money',
    phoneHelp: 'Le numéro qui recevra la demande de paiement.',
    operatorGuess: (name: string) => `Numéro ${name} reconnu`,
    pay: (amount: string) => `Payer ${amount}`,
    paying: 'Envoi de la demande…',
    cancel: 'Annuler et revenir',
    noMethod: 'Aucun moyen de paiement n’est disponible pour le moment. Réessayez plus tard.',
    delayed: 'Délais possibles',
    attemptsLeft: (n: number) => (n === 1 ? 'Dernier essai possible' : `${n} essais possibles`),
    expiresIn: (m: number) => (m <= 1 ? 'Le lien expire dans moins d’une minute' : `Le lien expire dans ${m} minutes`),
    waitingTitle: 'Validez le paiement sur votre téléphone',
    waitingSent: (phone: string, operator: string) => `Une demande ${operator} a été envoyée au ${phone}.`,
    waitingPin: 'Saisissez votre code secret Mobile Money sur votre téléphone pour confirmer. GU Pay ne vous demandera jamais ce code.',
    waitingChecking: 'Vérification auprès de l’opérateur…',
    waitingLong: 'Rien reçu ? Suivez ces étapes sur votre téléphone :',
    waitingKeep: 'Vous pouvez garder cette page ouverte : elle se met à jour toute seule.',
    paidTitle: 'Paiement confirmé',
    paidText: (amount: string, merchant: string) => `${amount} ont été payés à ${merchant}.`,
    failedTitle: 'Paiement non abouti',
    failedText: 'Le paiement n’a pas pu être effectué après plusieurs essais. Revenez au site pour recommencer.',
    expiredTitle: 'Lien expiré',
    expiredText: 'Ce lien de paiement n’est plus valable. Revenez au site pour en obtenir un nouveau.',
    cancelledTitle: 'Paiement annulé',
    cancelledText: 'Vous avez annulé ce paiement.',
    back: 'Revenir au site',
    notFoundTitle: 'Lien de paiement invalide',
    notFoundText: 'Ce lien n’existe pas ou n’est plus valable. Vérifiez l’adresse ou revenez au site du marchand.',
    networkTitle: 'Connexion impossible',
    networkText: 'Vérifiez votre connexion internet puis réessayez.',
    retry: 'Réessayer',
    tooMany: 'Trop de tentatives rapprochées. Patientez une minute.',
    invalidPhone: 'Saisissez un numéro de mobile valide de ce pays.',
    secured: 'Paiement traité par GU Pay · Global Underscore',
}

/** Provider failure codes (PawaPay v2 and GU Pay) → what the payer can understand and do. */
const FAILURES: Record<string, string> = {
    PAYMENT_NOT_APPROVED: 'Le paiement n’a pas été validé sur le téléphone. Vous pouvez réessayer.',
    INSUFFICIENT_BALANCE: 'Le solde du compte Mobile Money est insuffisant.',
    PAYER_NOT_FOUND: 'Aucun compte Mobile Money n’existe pour ce numéro chez cet opérateur.',
    PAYER_LIMIT_REACHED: 'La limite de transactions du compte est atteinte.',
    WALLET_LIMIT_REACHED: 'La limite du compte Mobile Money est atteinte.',
    PAYMENT_IN_PROGRESS: 'Un autre paiement est déjà en attente sur ce numéro. Terminez-le puis réessayez.',
    CUSTOMER_NOT_ELIGIBLE: 'Ce compte Mobile Money ne peut pas payer. Contactez votre opérateur.',
    INVALID_PHONE_NUMBER: 'Le numéro saisi n’est pas valide pour cet opérateur.',
    INVALID_PROVIDER: 'Ce numéro ne correspond pas à l’opérateur choisi.',
    AMOUNT_OUT_OF_BOUNDS: 'Le montant dépasse les limites de cet opérateur.',
    PROVIDER_TEMPORARILY_UNAVAILABLE: 'L’opérateur est momentanément indisponible. Réessayez dans quelques minutes.',
}

export function failureMessage(code: string | null | undefined): string {
    return (code && FAILURES[code]) || 'Le paiement n’a pas abouti. Vous pouvez réessayer.'
}
