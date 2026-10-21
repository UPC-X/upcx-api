@US38
Feature: Confirming the delivery
  The sale closes only when both students confirm that the delivery happened on campus.

  Background:
    Given Ana is a verified student
    And Bruno is a verified student
    And Ana published a listing delivered at the "Monterrico" campus
    And Bruno contacted Ana about the listing
    And Bruno and Ana accepted a meeting

  Scenario: Both students confirm and the sale is completed
    When Bruno confirms the delivery
    And Ana confirms the delivery
    Then the deal is "completed"
    And the listing is sold
    And both students can rate each other

  Scenario: Only one student confirmed
    When Bruno confirms the delivery
    Then the deal stays pending
    And neither student can rate the other yet
