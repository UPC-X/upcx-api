Feature: Access with an institutional email
  Students join UPC-X with their @upc.edu.pe mailbox and activate the account with a one-time code.

  @US01
  Scenario: A student registers with an institutional email
    Given a student enters an email ending in "@upc.edu.pe"
    When they request the registration
    Then the system validates the domain and emails an activation code to that mailbox

  @US01
  Scenario Outline: Commercial and external emails are rejected
    Given a student enters the email "<email>"
    When they request the registration
    Then the registration is refused because only @upc.edu.pe accounts are allowed
    And no activation code is sent

    Examples:
      | email                               |
      | estudiante.sintetico@gmail.com      |
      | estudiante.sintetico@outlook.com    |
      | estudiante.sintetico@upc.edu.pe.com |

  @US02
  Scenario: The exact code activates the account before it expires
    Given a registered student received the activation code
    When they enter the exact code before it expires
    Then the account is activated and the verification is confirmed

  @US02
  Scenario Outline: A wrong or expired code is denied and a new one can be requested
    Given a registered student received the activation code
    And the code <problem>
    When they submit the verification
    Then access is denied
    And once a minute has passed they can request a new code that activates the account

    Examples:
      | problem                         |
      | does not match the one issued   |
      | has already expired             |
