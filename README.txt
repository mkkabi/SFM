================================================================================
SFM (Simple Financial Management) — Інструкція зі встановлення та запуску
================================================================================

1. СИСТЕМНІ ВИМОГИ (JAVA 21+)
--------------------------------------------------------------------------------
Для роботи цього застосунку потрібна Java Development Kit (JDK) версії 21 або вище.

- Завантажте та встановіть відповідну версію Java з офіційного сайту Oracle.
- Офіційний архів релізів Oracle JDK 21 доступний за посиланням:
  https://www.oracle.com/java/technologies/javase/jdk21-archive-downloads.html

Після встановлення ви можете перевірити версію Java, відкривши термінал або
командний рядок та виконавши команду:
  java -version


2. ЗАПУСК ЗАСТОСУНКУ
--------------------------------------------------------------------------------
1. Переконайтесь, що Java 21+ встановлена та налаштована у системній змінній PATH.
2. Відкрийте термінал або командний рядок у папці, де знаходиться скомпільований
   JAR-файл застосунку.
3. Запустіть застосунок командою:
     java -jar <назва-файлу>.jar

Під час першого запуску застосунок автоматично створить файл бази даних SQLite з назвою
"finance_app.db" у тій самій директорії, де розташований JAR-файл.


3. ПОЧАТКОВЕ НАЛАШТУВАННЯ ТА ДЕМОНСТРАЦІЙНІ ДАНІ (ОБЕРІТЬ ОДИН ВАРІАНТ)
--------------------------------------------------------------------------------
Після запуску застосунку відкрийте браузер і перейдіть за одним із наведених нижче
посилань залежно від того, чи потрібні вам тестові демонстраційні дані:

- Варіант А — Запустити з демонстраційними даними:
  http://localhost:8080/sample-data
  Автоматично заповнює базу даних тестовими рахунками, депозитами та транзакціями
  для ознайомлення з можливостями системи.

- Варіант Б — Запустити з порожньою базою даних:
  http://localhost:8080/
  Відкриває застосунок без завантаження демонстраційних даних, щоб ви могли одразу
  працювати з власними фінансовими записами.

ВАЖЛИВА ПРИМІТКА ЩОДО ДЕМОНСТРАЦІЙНИХ ДАНИХ:
Після створення рахунку, завантажити демонстраційні дані пізніше буде неможливо.
Щоб завантажити демонстраційні дані після цього, потрібно:
  1. Зупинити застосунок.
  2. Видалити файл "finance_app.db" із папки із JAR-файлом.
  3. Перезапустити застосунок і спочатку відкрити http://localhost:8080/sample-data.


4. ПОСІБНИК КОРИСТУВАЧА
--------------------------------------------------------------------------------
Детальні інструкції щодо роботи з рахунками, переказами, депозитами, дорогоцінними
металами та інструментами аналізу інфляції дивіться на сторінці «Довідка» (Help)
безпосередньо у веб-інтерфейсі застосунку.




================================================================================
SFM (Smart Financial Management) Application - Quick Start Guide
================================================================================
1. PREREQUISITES: INSTALL JAVA (VERSION 21 OR HIGHER)
--------------------------------------------------------------------------------
This application requires Java 21 or newer to run.

- Download Oracle JDK 21 from the official Oracle archive:
  https://www.oracle.com/java/technologies/javase/jdk21-archive-downloads.html

- Run the installer for your operating system (Windows, macOS, or Linux) and
  follow the on-screen instructions.

- (Optional) Verify your installation by opening a terminal or command prompt
  and running:
  java -version


2. LAUNCHING THE APPLICATION
--------------------------------------------------------------------------------
Once Java 21+ is installed, launch the compiled application JAR file:

1. Open a terminal or command prompt and navigate to the folder containing the
   compiled JAR file.

2. Run the following command (replace <filename>.jar with the actual JAR name):
   java -jar <filename>.jar

On startup, the application will automatically create a local SQLite database
file named "finance_app.db" in the exact same directory as the JAR file.


3. FIRST-TIME ACCESS & DATABASE SETUP (CHOOSE ONE OPTION)
--------------------------------------------------------------------------------

After the server starts (look for "Started SfmApplication" in the console),
open your web browser and choose ONE of the following initialization options:

OPTION A: Load Demo / Sample Data (Recommended for Testing)

- Navigate to: http://localhost:8080/sample-data
- This will automatically populate your database with sample cash accounts,

  term deposits, precious metal holdings, and historical transactions.



OPTION B: Start with a Clean / Empty Database

- Navigate to: http://localhost:8080/
- This launches the application with no pre-loaded accounts or transactions.



IMPORTANT NOTE ON DEMO DATA:

Once an account is created, it will no longer be possible to install the sample
data automatically. If you change your mind later and want to load the demo data:

  1. Stop the running application (press Ctrl+C in the terminal).
  2. Delete the "finance_app.db" file located next to the JAR file.
  3. Restart the application and visit http://localhost:8080/sample-data first.


4. USER MANUAL & DOCUMENTATION

--------------------------------------------------------------------------------

For detailed instructions on managing accounts, tracking precious metals,
transferring funds, and analyzing inflation data, please refer to the built-in
Help page directly inside the application navigation menu once running.

================================================================================