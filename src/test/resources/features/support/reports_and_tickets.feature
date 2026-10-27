@Support
Feature: Reporting a listing and contacting support
  A verified student can ask the team to review a listing or receive a support ticket number.
  The report does not penalize the listing automatically. Visitors can submit a private support request.

  Background:
    Given Ana is a verified student
    And Bruno is a verified student
    And Ana published a listing delivered at the "Monterrico" campus

  @US28
  Scenario: A report is received and only the seller sees the review flag
    When Bruno reports the listing because "misleading" with detail "Descripción sintética inconsistente"
    Then the report is received with status "open"
    And Ana sees the listing is under review
    And Bruno cannot see the listing review flag

  @US28
  Scenario: Reporting requires a reason
    When Bruno reports the listing without a reason
    Then support rejects the request with status 400

  @US28
  Scenario: A student has one open report for the listing
    Given Bruno reported the listing because "suspected_fraud"
    When Bruno reports the listing because "other" with detail "Segundo reporte sintético"
    Then support rejects the request with status 409
    And the support error code is "report.already_open"

  @US28
  Scenario: The seller cannot report their own listing
    When Ana reports the listing because "other" with detail "Reporte propio sintético"
    Then support rejects the request with status 403
    And the support error code is "report.own"

  @US50
  Scenario: An authenticated student receives a support ticket number
    When Bruno contacts support about "Acceso sintético" saying "Necesito ayuda con una cuenta de demostración"
    Then the support ticket is received with status "open"
    And Bruno can find that ticket in their support requests
    And Ana cannot find that ticket in their support requests

  @US50
  Scenario: Incomplete support forms are refused
    When Bruno contacts support about "" saying "Consulta sintética"
    Then support rejects the request with status 400

  @US50
  Scenario: A visitor receives a receipt without opening an account
    When a visitor contacts support from "visitor@example.test" about "Consulta sintética" saying "Quiero conocer el producto"
    Then the visitor support ticket is received with status "open"
    And Bruno cannot find that ticket in their support requests
    And Ana cannot find that ticket in their support requests

  @US50
  Scenario: A visitor must provide a valid contact email
    When a visitor contacts support from "invalid" about "Consulta sintética" saying "Quiero conocer el producto"
    Then support rejects the request with status 400
