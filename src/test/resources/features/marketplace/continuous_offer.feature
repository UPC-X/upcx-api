@US14
Feature: Offering something continuously
  A seller of food, services or tutoring marks the listing as a continuous offer. It stays available while students
  coordinate and complete deliveries, until the seller turns it back into a single item.

  Background:
    Given Ana is a verified student
    And Bruno is a verified student
    And Carla is a verified student
    And Ana published a continuous offer delivered at the "Monterrico" campus

  Scenario: A continuous offer stays available after a delivery
    When Bruno and Ana complete a delivery of the offer
    Then the offer is still available in the catalog
    And Carla can agree a meeting for the same offer
    And Bruno can coordinate another purchase in the same conversation

  Scenario: A continuous offer is never marked as sold by hand
    When Ana marks the offer as sold
    Then the change is refused because a continuous offer stays available
    And the offer is still available in the catalog

  Scenario: The seller turns the continuous offer back into a single item
    When Ana turns off the continuous offer
    Then the listing is no longer identified as a continuous offer
    And the first meeting both students accept reserves it
