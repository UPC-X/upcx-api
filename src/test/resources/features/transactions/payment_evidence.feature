Feature: Sharing and reviewing a payment receipt
  The buyer may attach the transfer receipt to the agreed deal and the seller declares whether the money arrived.
  UPC-X keeps both statements for the two students and never certifies a payment.

  Background:
    Given Ana is a verified student
    And Bruno is a verified student
    And Ana published a listing delivered at the "Villa" campus
    And Bruno contacted Ana about the listing
    And Bruno and Ana accepted a meeting

  @US36
  Scenario: The buyer attaches the receipt of the transfer
    When Bruno attaches the receipt of a "yape" payment of 40.00 ending in "4821"
    Then the conversation keeps the receipt as "sent" with its method, amount and reference
    And only Bruno and Ana can see the receipt

  @US36
  Scenario: A file that is not a JPEG or PNG image is refused
    When Bruno attaches a PDF file as the receipt
    Then the receipt is refused with the allowed formats
    And the conversation has no receipts

  @US37
  Scenario: The seller declares the payment received
    Given Bruno attached the receipt of the payment
    When Ana declares the payment received
    Then the receipt is "received" by Ana

  @US37
  Scenario: The seller does not recognise the payment
    Given Bruno attached the receipt of the payment
    When Ana reports a discrepancy because "No veo el abono en mi cuenta"
    Then the receipt is "disputed" by Ana with the note "No veo el abono en mi cuenta"

  @US37
  Scenario: The buyer corrects a disputed receipt
    Given Bruno attached the receipt of the payment
    And Ana reported a discrepancy
    When Bruno attaches a corrected receipt
    Then the conversation keeps the disputed receipt and its correction

  @US37
  Scenario: Nobody reviews their own receipt
    Given Bruno attached the receipt of the payment
    When Bruno declares the payment received
    Then the declaration is refused because the receipt is Bruno's own
    And the receipt is still "sent"
