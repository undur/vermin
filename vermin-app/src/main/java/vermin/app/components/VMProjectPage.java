package vermin.app.components;

import java.io.IOException;
import java.util.List;

import ng.appserver.NGActionResults;
import ng.appserver.NGContext;
import ng.appserver.http.NGResponses;
import ng.appserver.templating.NGComponent;
import vermin.app.Application;
import vermin.core.Build;
import vermin.core.Project;
import vermin.core.ProjectStore;

public class VMProjectPage extends NGComponent {

	public Project project;
	public Build currentBuild;

	public VMProjectPage( NGContext context ) {
		super( context );
	}

	public List<Build> builds() throws IOException {
		return Application.vermin().builds().builds( project.name() );
	}

	public String editURL() {
		return "/edit/" + project.name();
	}

	public String currentBuildURL() {
		return "/build/%s/%s".formatted( project.name(), currentBuild.number() );
	}

	public String currentBuildTime() {
		return VMFormat.timestamp( currentBuild.queued() );
	}

	public String currentBuildDuration() {
		return VMFormat.duration( currentBuild );
	}

	public String currentBuildCommit() {
		return VMFormat.commit( currentBuild );
	}

	public NGActionResults build() throws IOException {
		return build( project.name() );
	}

	/**
	 * Builds the project as it is now, which may not be how it was when the page was rendered
	 */
	static NGActionResults build( final String projectName ) throws IOException {
		final ProjectStore.Stored stored = Application.vermin().projects().load( projectName );

		if( stored == null ) {
			return NGResponses.of( 404, "The project is gone" );
		}

		final Build build = Application.vermin().build( stored.project() );
		return Application.redirect( "/build/%s/%s".formatted( build.project(), build.number() ) );
	}
}
