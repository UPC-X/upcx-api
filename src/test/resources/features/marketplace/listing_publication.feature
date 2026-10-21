@US07
Feature: Publishing a listing
  A seller offers a product to the campus community with its title, price, category, condition and campus.

  Background:
    Given Ana is a verified student
    And Bruno is a verified student

  Scenario: A listing with complete data is published to the catalog
    Given Ana fills in every required field of a listing
    When Ana confirms the publication
    Then the listing is saved
    And Bruno finds it in the catalog

  Scenario Outline: A listing missing required data is not published
    Given Ana fills in a listing but leaves out the <field>
    When Ana confirms the publication
    Then the publication is stopped with a request to review the required fields
    And Bruno does not find it in the catalog

    Examples:
      | field  |
      | price  |
      | campus |
