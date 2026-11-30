package vermin.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Builds real git repositories, but with a shell script standing in for Maven
 */
class VerminTest {

	@TempDir
	Path _directory;

	private Path _home;
	private Path _source;

	@BeforeEach
	void setup() throws Exception {
		_home = Files.createDirectories( _directory.resolve( "home" ) );
		_source = Files.createDirectories( _directory.resolve( "source" ) );
		Files.writeString( _source.resolve( "pom.xml" ), "<project/>" );
		exec( "git", "init", "-q", "-b", "main" );
		exec( "git", "add", "." );
		exec( "git", "-c", "user.name=test", "-c", "user.email=test@example.com", "-c", "commit.gpgsign=false", "commit", "-q", "-m", "First" );
	}

	private void exec( final String... command ) throws Exception {
		assertEquals( 0, new ProcessBuilder( command ).directory( _source.toFile() ).inheritIO().start().waitFor() );
	}

	private void maven( final String script ) throws IOException {
		final Path maven = _directory.resolve( "mvn" );
		Files.writeString( maven, "#!/bin/sh\n" + script + "\n" );
		maven.toFile().setExecutable( true );
		Files.writeString( _home.resolve( "vermin.toml" ), "maven = \"%s\"\nsharedRepository = \"\"\n\n[[jdks]]\nname = \"current\"\nhome = \"%s\"\n".formatted( maven, System.getProperty( "java.home" ) ) );
	}

	private Project project( final String branch, final String arguments ) {
		return new Project( "thing", _source.toUri().toString(), branch, "current", null, Project.Goal.INSTALL, arguments, null, null );
	}

	private static Build await( final Vermin vermin, final Build build, final Build.Status... statuses ) throws Exception {
		final Instant deadline = Instant.now().plus( Duration.ofSeconds( 20 ) );

		while( Instant.now().isBefore( deadline ) ) {
			final Build current = vermin.builds().build( build.project(), build.number() );

			if( List.of( statuses ).contains( current.status() ) ) {
				return current;
			}

			Thread.sleep( 20 );
		}

		throw new AssertionError( "Still " + vermin.builds().build( build.project(), build.number() ) );
	}

	private static String log( final Vermin vermin, final Build build ) throws IOException {
		return Files.readString( vermin.builds().log( build.project(), build.number() ) );
	}

	@Test
	void successfulBuild() throws Exception {
		maven( "echo \"home: $JAVA_HOME\"; for a in \"$@\"; do echo \"arg: $a\"; done; ls" );
		final Vermin vermin = new Vermin( _home );
		final Build build = await( vermin, vermin.build( project( "main", "-DskipTests '-Da=b c'" ) ), Build.Status.SUCCESS );

		assertEquals( 1, build.number() );
		assertEquals( 40, build.commit().length() );

		final String log = log( vermin, build );
		assertTrue( log.contains( "home: " + System.getProperty( "java.home" ) ), log );
		assertTrue( log.contains( "arg: -Da=b c\n" ), log );
		assertTrue( log.contains( "arg: install\n" ), log );
		assertTrue( log.contains( "  pom.xml\n" ), log );
		assertEquals( 2, vermin.build( project( "main", null ) ).number() );
	}

	@Test
	void applicationBuildPassesItsSettingsToMaven() throws Exception {
		maven( "for a in \"$@\"; do echo \"arg: $a\"; done" );
		final Vermin vermin = new Vermin( _home );
		final Project project = new Project( "thing", _source.toUri().toString(), "main", "current", "app/pom.xml", Project.Goal.PACKAGE, null, "/opt/jdk-27/bin/java", "prod" );
		final String log = log( vermin, await( vermin, vermin.build( project ), Build.Status.SUCCESS ) );

		for( final String argument : List.of( "-f", "app/pom.xml", "-Dlaunch.jvm=/opt/jdk-27/bin/java", "-Dbuild.env=prod", "clean", "package" ) ) {
			assertTrue( log.contains( "arg: " + argument + "\n" ), log );
		}
	}

	@Test
	void failedBuild() throws Exception {
		maven( "exit 1" );
		final Vermin vermin = new Vermin( _home );
		await( vermin, vermin.build( project( "main", null ) ), Build.Status.FAILURE );
	}

	@Test
	void missingBranchFailsWithoutRunningMaven() throws Exception {
		maven( "echo MAVEN RAN" );
		final Vermin vermin = new Vermin( _home );
		final Build build = await( vermin, vermin.build( project( "nope", null ) ), Build.Status.FAILURE );
		assertNull( build.commit() );
		assertFalse( log( vermin, build ).contains( "MAVEN RAN" ) );
	}

	@Test
	void missingMavenIsExplainedInTheLog() throws Exception {
		maven( "true" );
		Files.delete( _directory.resolve( "mvn" ) );
		final Vermin vermin = new Vermin( _home );
		final Build build = await( vermin, vermin.build( project( "main", null ) ), Build.Status.FAILURE );
		assertTrue( log( vermin, build ).contains( "vermin: " ) );
	}

	@Test
	void unreadableSettingsAreExplainedInTheLog() throws Exception {
		Files.writeString( _home.resolve( "vermin.toml" ), "nope = \"x\"\n" );
		final Vermin vermin = new Vermin( _home );
		final Build build = await( vermin, vermin.build( project( "main", null ) ), Build.Status.FAILURE );
		assertTrue( log( vermin, build ).contains( "unknown key 'nope'" ) );
	}

	@Test
	void cancelRunningAndQueued() throws Exception {
		maven( "echo started; sleep 60" );
		final Vermin vermin = new Vermin( _home );
		final Build first = await( vermin, vermin.build( project( "main", null ) ), Build.Status.RUNNING );
		final Build second = vermin.build( project( "main", null ) );
		assertNotEquals( first.number(), second.number() );
		assertEquals( second.number(), vermin.build( project( "main", null ) ).number(), "An already waiting build is reused" );

		vermin.cancel( "thing", second.number() );
		assertEquals( Build.Status.CANCELLED, vermin.builds().build( "thing", second.number() ).status() );

		vermin.cancel( "thing", first.number() );
		await( vermin, first, Build.Status.CANCELLED );
	}

	@Test
	void unfinishedBuildsAreInterruptedAtStartup() throws Exception {
		final BuildStore store = new BuildStore( _home.resolve( "builds" ) );
		store.save( store.create( project( "main", null ) ).running() );
		assertEquals( Build.Status.INTERRUPTED, new Vermin( _home ).builds().latest( "thing" ).status() );
	}

	@Test
	void projectRoundTrip() throws Exception {
		final ProjectStore store = new ProjectStore( _home.resolve( "projects" ) );
		final Project project = new Project( "my.project-1", "git@example.com:a/b.git", "feature/x", "JDK 27", "app/pom.xml", Project.Goal.PACKAGE, "-Dx=\"þetta \\ er\"", "/opt/jdk-27/bin/java", "prod" );
		store.save( project, null );
		assertEquals( project, store.load( "my.project-1" ).project() );
		assertThrows( ProjectStore.ConflictException.class, () -> store.save( project, null ) );
	}

	@Test
	void savingOverSomeoneElsesChangesIsRefused() throws Exception {
		final ProjectStore store = new ProjectStore( _home.resolve( "projects" ) );
		final Project project = project( "main", null );
		store.save( project, null );
		final String source = store.load( "thing" ).source();
		Files.writeString( _home.resolve( "projects/thing.toml" ), source + "# Mine!\n" );
		assertThrows( ProjectStore.ConflictException.class, () -> store.save( project, source ) );
	}

	@Test
	void brokenProjectsDontHideTheOthers() throws Exception {
		final ProjectStore store = new ProjectStore( _home.resolve( "projects" ) );
		store.save( project( "main", null ), null );
		Files.writeString( _home.resolve( "projects/bad.toml" ), "git = " );
		Files.writeString( _home.resolve( "projects/unknown.toml" ), "goal = \"install\"\nnope = \"x\"\n" );
		assertEquals( 1, store.list().projects().size() );
		assertEquals( 2, store.list().broken().size() );
	}

	@Test
	void unsafeValuesAreRefused() {
		assertFalse( Project.isValidName( "../x" ) );
		assertFalse( Project.isValidName( ".x" ) );
		assertFalse( Project.isValidName( "-x" ) );
		assertFalse( project( "--upload-pack=x", null ).problems().isEmpty() );
		assertFalse( project( "main", "'unclosed" ).problems().isEmpty() );
		assertFalse( new Project( "a", "--x", "main", "j", "../pom.xml", Project.Goal.INSTALL, null, null, null ).problems().isEmpty() );
		assertTrue( project( "main", null ).problems().isEmpty() );
	}
}
