package vermin.app.components;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import ng.appserver.NGActionResults;
import ng.appserver.NGContext;
import ng.appserver.templating.NGComponent;
import vermin.app.Application;
import vermin.core.Project;
import vermin.core.ProjectStore;
import vermin.core.Settings;

/**
 * Creates a project, or edits one if {@link #edit} is called first
 */
public class VMEditProjectPage extends NGComponent {

	public String projectName;
	public String git;
	public String branch = "main";
	public String pom = "pom.xml";
	public String jdk;
	public Project.Goal goal = Project.Goal.INSTALL;
	public String mavenArguments;
	public String launchJvm;
	public String buildEnv;

	public String currentJDK;
	public Project.Goal currentGoal;
	public String currentProblem;
	public List<String> problems = List.of();

	/** The project's file when editing started. Null if we're creating a project */
	private String _source;

	private final List<String> _jdks;

	public VMEditProjectPage( NGContext context ) throws IOException {
		super( context );
		_jdks = new ArrayList<>( Application.vermin().settings().jdks().stream().map( Settings.JDK::name ).toList() );
		jdk = _jdks.isEmpty() ? null : _jdks.getFirst();
	}

	public void edit( final ProjectStore.Stored stored ) {
		final Project project = stored.project();
		_source = stored.source();
		projectName = project.name();
		git = project.git();
		branch = project.branch();
		pom = project.pom();
		jdk = project.jdk();
		goal = project.goal();
		mavenArguments = project.mavenArguments();
		launchJvm = project.launchJvm();
		buildEnv = project.buildEnv();

		// A JDK that's gone from the settings must not be replaced by another just because the project gets saved
		if( !_jdks.contains( jdk ) ) {
			_jdks.add( jdk );
		}
	}

	public boolean isNew() {
		return _source == null;
	}

	public String title() {
		return isNew() ? "New project" : projectName;
	}

	public String cancelURL() {
		return isNew() ? "/" : "/project/" + projectName;
	}

	/** Kept the same for the life of the page, since the form identifies JDKs by their index */
	public List<String> jdks() {
		return _jdks;
	}

	public List<Project.Goal> goals() {
		return List.of( Project.Goal.values() );
	}

	public NGActionResults save() throws IOException {
		final Project project = new Project( projectName, git, branch, jdk, pom, goal, mavenArguments, launchJvm, buildEnv );
		problems = project.problems();

		if( !problems.isEmpty() ) {
			return null;
		}

		try {
			Application.vermin().projects().save( project, _source );
		}
		catch( final ProjectStore.ConflictException e ) {
			problems = List.of( e.getMessage() );
			return null;
		}

		return Application.redirect( "/project/" + project.name() );
	}
}
